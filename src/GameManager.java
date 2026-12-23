package src;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;

import com.google.gson.JsonObject;

public class GameManager implements Runnable {
    private static final int MAX_REQUEST_LENGTH = 4096;
    private final BufferedReader fromClient;
    private final PrintWriter toClient;
    private final AccountList accountList;
    private final Properties prop;
    private final String clientId;

    private String username;
    private boolean isLogged;

    public GameManager(Socket socket, String clientId, Properties properties, AccountList accountList)
            throws IOException {
        this.prop = properties;
        this.accountList = accountList;
        this.clientId = clientId;
        fromClient = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        toClient = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
    }

    static String readRequest(Reader reader) throws IOException {
        StringBuilder request = new StringBuilder();
        int character;
        while ((character = reader.read()) != -1) {
            if (character == '\n')
                return request.toString();
            if (character == '\r')
                continue;
            if (request.length() == MAX_REQUEST_LENGTH)
                throw new IOException("Client request exceeds the maximum length.");
            request.append((char) character);
        }
        return request.length() == 0 ? null : request.toString();
    }

    private GameProtocol.Request readRpcRequest() throws IOException {
        String line = readRequest(fromClient);
        if (line == null)
            throw new IOException();
        try {
            return GameProtocol.parseRequest(line);
        } catch (GameProtocol.RpcException exception) {
            GameProtocol.writeError(toClient, exception.id, exception.code, exception.getMessage());
            return null;
        }
    }

    @Override
    public void run() {
        int guessLimit = Integer.parseInt(prop.getProperty("guessLimit"));
        try {
            while (true) {
                while (!isLogged) {
                    GameProtocol.Request request = readRpcRequest();
                    if (request == null)
                        continue;
                    if ("exit".equals(request.method)) {
                        GameProtocol.writeResult(toClient, request.id, successResult());
                        return;
                    }
                    try {
                        JsonObject result = dispatchAuthentication(request, guessLimit);
                        GameProtocol.writeResult(toClient, request.id, result);
                    } catch (GameProtocol.RpcException exception) {
                        GameProtocol.writeError(toClient, request.id, exception.code, exception.getMessage());
                    } catch (IOException exception) {
                        GameProtocol.writeError(toClient, request.id, -32000, exception.getMessage());
                    }
                }

                int portMulticast = Integer.parseInt(prop.getProperty("port_multicast"));
                int ttl = Integer.parseInt(prop.getProperty("time_to_live"));
                InetAddress multicastAddress = InetAddress.getByName(prop.getProperty("address_multicast"));
                try (MulticastSocket multicastSocket = new MulticastSocket(portMulticast)) {
                    multicastSocket.setTimeToLive(ttl);
                    multicastSocket.joinGroup(new InetSocketAddress(multicastAddress, portMulticast), null);

                    while (isLogged) {
                        GameProtocol.Request request = readRpcRequest();
                        if (request == null)
                            continue;
                        try {
                            JsonObject result = dispatchGame(request, guessLimit, multicastSocket,
                                    multicastAddress, portMulticast);
                            GameProtocol.writeResult(toClient, request.id, result);
                        } catch (GameProtocol.RpcException exception) {
                            GameProtocol.writeError(toClient, request.id, exception.code, exception.getMessage());
                        } catch (IOException exception) {
                            GameProtocol.writeError(toClient, request.id, -32000, exception.getMessage());
                        }
                    }
                }
            }
        } catch (IOException exception) {
            if (exception.getMessage() == null)
                System.out.println("Client " + clientId + " disconnected.");
            else
                System.err.println("Client " + clientId + " request failed: " + exception.getMessage());
        } finally {
            if (isLogged) {
                accountList.logout(username);
                isLogged = false;
            }
        }
    }

    private JsonObject dispatchAuthentication(GameProtocol.Request request, int guessLimit)
            throws IOException, GameProtocol.RpcException {
        switch (request.method) {
            case "ping":
                return successResult();
            case "clientId": {
                JsonObject result = successResult();
                result.addProperty("clientId", clientId);
                return result;
            }
            case "register": {
                String name = GameProtocol.requireString(request.params, "username");
                String password = GameProtocol.requireString(request.params, "password");
                JsonObject result = new JsonObject();
                if (name.isBlank() || password.isBlank()) {
                    result.addProperty("success", false);
                    result.addProperty("message", "Enter a username and password.");
                    return result;
                }
                boolean registered = accountList.addIfAbsent(new Account(name, password));
                result.addProperty("success", registered);
                result.addProperty("message", registered
                        ? "Account created. Log in to play."
                        : "Username is already taken.");
                return result;
            }
            case "login": {
                String name = GameProtocol.requireString(request.params, "username");
                String password = GameProtocol.requireString(request.params, "password");
                JsonObject result = new JsonObject();
                if (!accountList.isRegistered(name, password)) {
                    result.addProperty("success", false);
                    result.addProperty("message", "Incorrect username or password.");
                    return result;
                }
                String word = accountList.getWord(name) == null
                        ? Server.generateWord(prop.getProperty("dictionary"))
                        : null;
                if (!accountList.login(name, guessLimit, word)) {
                    result.addProperty("success", false);
                    result.addProperty("message", "This account is already logged in.");
                    return result;
                }
                username = name;
                isLogged = true;
                result.addProperty("success", true);
                result.addProperty("message", "Signed in.");
                return result;
            }
            default:
                throw new GameProtocol.RpcException(-32601, "Log in first.");
        }
    }

    private JsonObject dispatchGame(GameProtocol.Request request, int guessLimit,
            MulticastSocket multicastSocket, InetAddress multicastAddress, int portMulticast)
            throws IOException, GameProtocol.RpcException {
        switch (request.method) {
            case "ping":
                return successResult();
            case "guess": {
                String guess = GameProtocol.requireString(request.params, "word");
                String word = accountList.getWord(username);
                if (word == null)
                    throw new GameProtocol.RpcException(-32000, "No active game. Start a new game.");
                if (guess.length() != word.length() || !guess.matches("[a-zA-Z]+"))
                    throw new GameProtocol.RpcException(-32000, "Guess must contain five letters (A-Z).");
                if (!accountList.recordGuess(username))
                    throw new GameProtocol.RpcException(-32000, "No guesses remain. Start a new game.");
                guess = guess.toLowerCase(Locale.ROOT);
                String feedback = WordleScorer.feedback(word, guess);
                boolean won = word.equals(guess);
                if (won && !accountList.markWinPending(username))
                    throw new GameProtocol.RpcException(-32000, "Could not save the winning guess.");
                int guessesRemaining = accountList.getGuesses(username);
                if (won) {
                    int tries = guessLimit - guessesRemaining;
                    if (!accountList.onWinning(username))
                        throw new GameProtocol.RpcException(-32000, "Could not record the win.");
                    accountList.onWinning(username, tries);
                } else if (guessesRemaining == 0) {
                    if (!accountList.recordLoss(username))
                        throw new GameProtocol.RpcException(-32000, "Could not record the loss.");
                    accountList.onLosing(username);
                }
                JsonObject result = new JsonObject();
                result.addProperty("feedback", feedback);
                result.addProperty("won", won);
                result.addProperty("guessesRemaining", guessesRemaining);
                return result;
            }
            case "info":
                return gameInfo();
            case "refresh": {
                String word = Server.generateWord(prop.getProperty("dictionary"));
                if (!accountList.startNewGame(username, guessLimit, word))
                    throw new GameProtocol.RpcException(-32000, "Could not start a new game.");
                return gameInfo();
            }
            case "stats": {
                Account account = accountList.getAccount(username);
                if (account == null)
                    throw new GameProtocol.RpcException(-32000, "Could not load statistics.");
                JsonObject result = new JsonObject();
                result.addProperty("username", account.username);
                result.addProperty("matches", account.numberOfMatches);
                result.addProperty("wins", account.numberOfWins);
                result.addProperty("currentWinStreak", account.currentWinStreak);
                result.addProperty("maxWinStreak", account.maxWinStreak);
                result.addProperty("averageTries", account.averageTries);
                return result;
            }
            case "share": {
                if (!accountList.hasGuessed(username))
                    throw new GameProtocol.RpcException(-32000, "You can share only after a win.");
                int attempts = guessLimit - accountList.getGuesses(username);
                String notification = username + " solved '" + accountList.getWord(username)
                        + "' in " + attempts + " guesses.";
                byte[] payload = notification.getBytes(StandardCharsets.UTF_8);
                DatagramPacket packet = new DatagramPacket(payload, payload.length, multicastAddress,
                        portMulticast);
                multicastSocket.send(packet);
                return successResult();
            }
            case "logout": {
                if (!accountList.logout(username))
                    throw new GameProtocol.RpcException(-32000, "You are not logged in.");
                isLogged = false;
                JsonObject result = successResult();
                result.addProperty("message", "Logged out.");
                return result;
            }
            default:
                throw new GameProtocol.RpcException(-32601, "Unknown request.");
        }
    }

    private JsonObject gameInfo() {
        JsonObject result = new JsonObject();
        result.addProperty("guessesRemaining", accountList.getGuesses(username));
        result.addProperty("solved", accountList.hasGuessed(username));
        return result;
    }

    private static JsonObject successResult() {
        JsonObject result = new JsonObject();
        result.addProperty("success", true);
        return result;
    }
}
