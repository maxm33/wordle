package src;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;

public final class WordleBehaviorTest {
    private static final Gson GSON = new Gson();

    private WordleBehaviorTest() {
    }

    public static void main(String[] args) throws Exception {
        clientIdsAreSixCharactersAndUniqueWhileActive();
        System.out.println("PASS client ID format and active uniqueness");
        requestFailuresDistinguishServerDisconnects();
        System.out.println("PASS server disconnect request classification");
        headerIconsContainRenderedPixels();
        System.out.println("PASS Font Awesome icons are rasterized");
        jsonRpcGameFlowPreservesFeedbackAndScores();
        System.out.println("PASS JSON-RPC validation, game flow, and atomic results");
        clientDisconnectClearsLoginState();
        System.out.println("PASS client disconnect clears login state");
        multicastMessagesUseTheirActualLength();
        System.out.println("PASS multicast payload decoding");
        requestLinesAreBounded();
        System.out.println("PASS bounded protocol lines");
        accountJsonFieldNamesRemainCompatible();
        System.out.println("PASS account JSON compatibility");
        printlistOnlyShowsWordsWhenRequested();
        System.out.println("PASS optional assigned-word listing");
        accountStateSavesWithoutChangingItsFormat();
        System.out.println("PASS atomic account persistence");
        emptyAccountDatabaseLoadsAsEmpty();
        System.out.println("PASS empty account database recovery");
        concurrentRegistrationCannotDuplicateAccounts();
        System.out.println("PASS concurrent account registration");
        newGamesOnlyResetTheRequestingPlayer();
        System.out.println("PASS private game reset isolation");
        gameResultsRequireServerRecordedGuessState();
        System.out.println("PASS server-authoritative game results");
        System.out.println("All Wordle behavior tests passed.");
    }

    private static void headerIconsContainRenderedPixels() {
        for (int codePoint : new int[] { 0xf05a, 0xf2f1 }) {
            BufferedImage icon = WordleFrame.renderIcon(codePoint, "test icon");
            int visiblePixels = 0;
            for (int y = 0; y < icon.getHeight(); y++) {
                for (int x = 0; x < icon.getWidth(); x++) {
                    if ((icon.getRGB(x, y) >>> 24) != 0) {
                        visiblePixels++;
                    }
                }
            }
            if (visiblePixels == 0) {
                throw new AssertionError("Icon U+" + Integer.toHexString(codePoint) + " rendered no pixels.");
            }
        }
    }

    private static void clientIdsAreSixCharactersAndUniqueWhileActive() {
        Set<String> activeClientIds = new HashSet<>();
        for (int index = 0; index < 100; index++) {
            String id = Server.createClientId(activeClientIds);
            if (!id.matches("[A-Za-z0-9]{6}"))
                throw new AssertionError("Invalid client ID: " + id);
        }
        assertEquals(100, activeClientIds.size(), "unique active client IDs");
    }

    private static void requestFailuresDistinguishServerDisconnects() {
        assertEquals(true, WordleFrame.isServerConnectionFailure(true,
                new java.io.IOException("Server disconnected.")), "transport failure closes active client");
        assertEquals(false, WordleFrame.isServerConnectionFailure(true,
                new GameProtocol.RpcException(-32000, "Invalid guess.")), "server response keeps client open");
        assertEquals(false, WordleFrame.isServerConnectionFailure(false,
                new java.io.IOException("Configuration failed.")), "configuration failure remains visible");
        assertEquals(true, WordleFrame.isServerConnectionFailure(false,
                new java.net.ConnectException("Connection refused.")), "connection refusal closes client");
    }

    private static void jsonRpcGameFlowPreservesFeedbackAndScores() throws Exception {
        Path dictionary = Files.createTempFile("wordle-private-dictionary", ".txt");
        Files.writeString(dictionary, "crane\n", StandardCharsets.UTF_8);
        AccountList accounts = new AccountList();
        accounts.add(new Account("test-user", "test-password"));
        accounts.login("test-user", 6, "cigar");
        accounts.logout("test-user");
        Properties properties = new Properties();
        properties.setProperty("guessLimit", "6");
        properties.setProperty("dictionary", dictionary.toString());
        properties.setProperty("time_to_live", "1");
        InetAddress multicastAddress = InetAddress.getByName("239.255.42.99");
        properties.setProperty("address_multicast", multicastAddress.getHostAddress());
        int multicastPort;
        try (DatagramSocket probe = new DatagramSocket(0)) {
            multicastPort = probe.getLocalPort();
        }
        properties.setProperty("port_multicast", Integer.toString(multicastPort));

        ExecutorService handlers = Executors.newSingleThreadExecutor();
        try (MulticastSocket receiver = new MulticastSocket(null);
                ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            receiver.setReuseAddress(true);
            receiver.bind(new InetSocketAddress(multicastPort));
            receiver.joinGroup(new InetSocketAddress(multicastAddress, multicastPort), null);
            receiver.setSoTimeout(5000);
            Socket client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
            Socket server = listener.accept();
            handlers.submit(() -> runGameManager(server, "game-client", properties, accounts));

            try (Socket clientSocket = client) {
                clientSocket.setSoTimeout(5000);
                TestRpcClient protocol = new TestRpcClient(clientSocket);
                assertJsonRpcEnvelopeErrors(protocol);
                assertEquals("game-client",
                        protocol.call("clientId", new JsonObject()).get("clientId").getAsString(),
                        "client ID before login");
                assertEquals(true, protocol.call("ping", new JsonObject()).get("success").getAsBoolean(),
                        "ping before login");

                JsonObject newAccount = protocol.call("register", credentials("new-user", "new-password"));
                assertEquals(true, newAccount.get("success").getAsBoolean(), "registration result");
                JsonObject duplicateAccount = protocol.call("register", credentials("new-user", "new-password"));
                assertEquals(false, duplicateAccount.get("success").getAsBoolean(),
                        "duplicate registration result");

                JsonObject login = protocol.call("login", credentials("test-user", "test-password"));
                assertEquals("Signed in.", login.get("message").getAsString(), "login response");
                assertEquals(true, login.get("success").getAsBoolean(), "login state");
                assertEquals(true, protocol.call("ping", new JsonObject()).get("success").getAsBoolean(),
                        "ping after login");

                try {
                    protocol.call("guess", params("word", "too-long"));
                    throw new AssertionError("Invalid guess did not produce a JSON-RPC error.");
                } catch (java.io.IOException expected) {
                    assertEquals("Guess must contain five letters (A-Z).", expected.getMessage(),
                            "invalid guess rejection");
                }

                JsonObject duplicateGuess = protocol.call("guess", params("word", "aaabc"));
                assertEquals("?  X  X  X  ?  ", duplicateGuess.get("feedback").getAsString(),
                        "duplicate-letter feedback");
                assertEquals(false, duplicateGuess.get("won").getAsBoolean(), "guess result");
                assertEquals(5, duplicateGuess.get("guessesRemaining").getAsInt(), "remaining guesses");

                JsonObject winningGuess = protocol.call("guess", params("word", "cigar"));
                assertEquals("+  +  +  +  +  ", winningGuess.get("feedback").getAsString(),
                        "winning feedback");
                assertEquals(true, winningGuess.get("won").getAsBoolean(), "winning result");
                assertEquals(4, winningGuess.get("guessesRemaining").getAsInt(), "winning guesses remaining");
                protocol.call("share", new JsonObject());

                byte[] message = new byte[512];
                DatagramPacket packet = new DatagramPacket(message, message.length);
                receiver.receive(packet);
                assertEquals("test-user solved 'cigar' in 2 guesses.",
                        new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8),
                        "shared result identity and content");

                JsonObject firstStats = protocol.call("stats", new JsonObject());
                assertEquals(1, firstStats.get("matches").getAsInt(), "win recorded with guess request");
                assertEquals(1, firstStats.get("wins").getAsInt(), "win counted with guess request");

                JsonObject newGame = protocol.call("refresh", new JsonObject());
                assertEquals(6, newGame.get("guessesRemaining").getAsInt(), "new game guesses");
                assertEquals(false, newGame.get("solved").getAsBoolean(), "new game win state");

                JsonObject refreshedGuess = protocol.call("guess", params("word", "cigar"));
                assertEquals("+  X  X  ?  ?  ", refreshedGuess.get("feedback").getAsString(),
                        "refreshed private answer");
                assertEquals(false, refreshedGuess.get("won").getAsBoolean(), "refreshed game result");
                JsonObject privateWin = protocol.call("guess", params("word", "crane"));
                assertEquals("+  +  +  +  +  ", privateWin.get("feedback").getAsString(),
                        "private answer can be solved");
                assertEquals(true, privateWin.get("won").getAsBoolean(), "private answer win");

                JsonObject secondStats = protocol.call("stats", new JsonObject());
                assertEquals(2, secondStats.get("matches").getAsInt(), "second win recorded atomically");
                assertEquals(2, secondStats.get("wins").getAsInt(), "second win counted atomically");

                protocol.call("refresh", new JsonObject());
                for (int attempt = 1; attempt <= 6; attempt++) {
                    JsonObject guess = protocol.call("guess", params("word", "cigar"));
                    assertEquals(6 - attempt, guess.get("guessesRemaining").getAsInt(),
                            "remaining guesses on loss path");
                }
                JsonObject lossStats = protocol.call("stats", new JsonObject());
                assertEquals(3, lossStats.get("matches").getAsInt(), "loss recorded with final guess");
                assertEquals(2, lossStats.get("wins").getAsInt(), "loss does not increment wins");
                assertEquals(0, lossStats.get("currentWinStreak").getAsInt(), "loss resets win streak");
                assertEquals(2.0, lossStats.get("averageTries").getAsDouble(),
                        "loss does not change average attempts per win");

                JsonObject logout = protocol.call("logout", new JsonObject());
                assertEquals("Logged out.", logout.get("message").getAsString(),
                        "logout response");
                JsonObject relogin = protocol.call("login", credentials("test-user", "test-password"));
                assertEquals(true, relogin.get("success").getAsBoolean(),
                        "login again on the same connection");
                JsonObject secondLogout = protocol.call("logout", new JsonObject());
                assertEquals("Logged out.", secondLogout.get("message").getAsString(),
                        "second logout on the same connection");
            } finally {
                server.close();
                receiver.leaveGroup(new InetSocketAddress(multicastAddress, multicastPort), null);
            }
        } finally {
            handlers.shutdownNow();
            handlers.awaitTermination(5, TimeUnit.SECONDS);
            Files.deleteIfExists(dictionary);
        }
    }

    private static void clientDisconnectClearsLoginState() throws Exception {
        String username = "disconnect-user";
        String clientId = "a1B2c3";
        AccountList accounts = new AccountList();
        accounts.add(new Account(username, "password"));
        accounts.login(username, 6, "crane");
        accounts.logout(username);
        InetAddress multicastAddress = InetAddress.getByName("239.255.42.99");
        int multicastPort;
        try (DatagramSocket probe = new DatagramSocket(0)) {
            multicastPort = probe.getLocalPort();
        }
        Properties properties = new Properties();
        properties.setProperty("guessLimit", "6");
        properties.setProperty("address_multicast", multicastAddress.getHostAddress());
        properties.setProperty("port_multicast", Integer.toString(multicastPort));
        properties.setProperty("time_to_live", "1");

        ExecutorService handlers = Executors.newSingleThreadExecutor();
        ByteArrayOutputStream serverOutput = new ByteArrayOutputStream();
        PrintStream originalOutput = System.out;
        try (PrintStream capturedOutput = new PrintStream(serverOutput, true, StandardCharsets.UTF_8)) {
            System.setOut(capturedOutput);
            try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Socket client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
                Socket server = listener.accept();
                Future<?> handler = handlers.submit(
                        () -> runGameManager(server, clientId, properties, accounts));
                try (Socket clientSocket = client) {
                    new TestRpcClient(clientSocket).call("login", credentials(username, "password"));
                }
                handler.get(5, TimeUnit.SECONDS);
                assertEquals(false, accounts.logout(username), "server clears login after client disconnects");
            } finally {
                handlers.shutdownNow();
                handlers.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            System.setOut(originalOutput);
        }
        if (!serverOutput.toString(StandardCharsets.UTF_8).contains("Client " + clientId + " disconnected."))
            throw new AssertionError("Disconnect log did not include the client ID.");
    }

    private static void assertJsonRpcEnvelopeErrors(TestRpcClient protocol) throws Exception {
        JsonObject request = new JsonObject();
        request.addProperty("jsonrpc", "1.0");
        request.addProperty("method", "info");
        request.addProperty("id", 7);
        JsonObject response = protocol.exchange(request.toString());
        assertEquals(-32600, response.getAsJsonObject("error").get("code").getAsInt(),
                "invalid JSON-RPC version code");
        assertEquals(7, response.get("id").getAsInt(), "invalid version response id");

        request.addProperty("jsonrpc", "2.0");
        request.addProperty("id", true);
        response = protocol.exchange(request.toString());
        assertEquals(-32600, response.getAsJsonObject("error").get("code").getAsInt(),
                "invalid JSON-RPC id code");
        assertEquals(true, response.get("id").isJsonNull(), "invalid id is not echoed");

        response = protocol.exchange("{");
        assertEquals(-32700, response.getAsJsonObject("error").get("code").getAsInt(),
                "malformed JSON-RPC error code");
        assertEquals(true, response.get("id").isJsonNull(), "malformed request id");

        request = new JsonObject();
        request.addProperty("jsonrpc", "2.0");
        request.addProperty("method", "info");
        request.addProperty("id", 8);
        request.add("params", new com.google.gson.JsonArray());
        response = protocol.exchange(request.toString());
        assertEquals(-32602, response.getAsJsonObject("error").get("code").getAsInt(),
                "invalid JSON-RPC params code");
        assertEquals(8, response.get("id").getAsInt(), "invalid params response id");
    }

    private static void requestLinesAreBounded() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("guessLimit", "6");
        ExecutorService handlers = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            try (Socket client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
                    Socket server = listener.accept()) {
                client.setSoTimeout(5000);
                Future<?> handler = handlers.submit(() -> {
                    try (Socket accepted = server) {
                        runGameManager(accepted, "bounded-client", properties, new AccountList());
                    } catch (java.io.IOException exception) {
                        throw new RuntimeException(exception);
                    }
                });
                BufferedReader response = new BufferedReader(
                        new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                byte[] oversizedRequest = ("x".repeat(4097) + "\n").getBytes(StandardCharsets.UTF_8);
                client.getOutputStream().write(oversizedRequest);
                client.getOutputStream().flush();
                handler.get(5, TimeUnit.SECONDS);
                if (response.readLine() != null) {
                    throw new AssertionError("Oversized request received a response.");
                }
            }
        } finally {
            handlers.shutdownNow();
            handlers.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static void multicastMessagesUseTheirActualLength() throws Exception {
        InetAddress multicastAddress = InetAddress.getByName("239.255.42.99");
        int port;
        try (DatagramSocket probe = new DatagramSocket(0)) {
            port = probe.getLocalPort();
        }

        MulticastSocket receiverSocket = new MulticastSocket(null);
        receiverSocket.setReuseAddress(true);
        receiverSocket.bind(new InetSocketAddress(port));
        receiverSocket.setSoTimeout(250);
        receiverSocket.joinGroup(new InetSocketAddress(multicastAddress, port), null);
        LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
        NotificationReceiver notificationReceiver = new NotificationReceiver(messages, receiverSocket);
        notificationReceiver.start();
        try (MulticastSocket sender = new MulticastSocket()) {
            byte[] content = "wordle".getBytes(StandardCharsets.UTF_8);
            byte[] buffer = Arrays.copyOf(content, 32);
            DatagramPacket packet = new DatagramPacket(buffer, content.length, multicastAddress, port);
            sender.send(packet);
            assertEquals("wordle", messages.poll(5, TimeUnit.SECONDS), "multicast payload");
        } finally {
            notificationReceiver.stop_1();
            receiverSocket.close();
            notificationReceiver.join(1000);
        }
    }

    private static JsonObject params(String name, String value) {
        JsonObject params = new JsonObject();
        params.addProperty(name, value);
        return params;
    }

    private static JsonObject credentials(String username, String password) {
        JsonObject params = new JsonObject();
        params.addProperty("username", username);
        params.addProperty("password", password);
        return params;
    }

    private static void accountJsonFieldNamesRemainCompatible() {
        Account account = new Account("sample-user", "sample-password");
        account.numberOfMatches = 4;
        account.numberOfWins = 3;
        AccountList accounts = new AccountList();
        accounts.add(account);
        assertEquals(true, accounts.login("sample-user", 6, "crane"), "initialize transient game state");
        accounts.recordGuess("sample-user");
        JsonObject json = JsonParser.parseString(GSON.toJson(account)).getAsJsonObject();
        Set<String> expectedFields = new HashSet<>(Arrays.asList(
                "username", "password", "currentWinStreak", "maxWinStreak",
                "numberOfMatches", "numberOfWins", "averageTries"));
        assertEquals(expectedFields, json.keySet(), "persisted account fields");
        assertEquals("sample-user", json.get("username").getAsString(), "persisted username");
        assertEquals("sample-password", json.get("password").getAsString(), "persisted password field");
    }

    private static void printlistOnlyShowsWordsWhenRequested() throws Exception {
        AccountList accounts = new AccountList();
        accounts.add(new Account("sample-user", "password"));
        accounts.login("sample-user", 6, "cigar");

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalOutput = System.out;
        try (PrintStream capturedOutput = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(capturedOutput);
            accounts.print();
            String hiddenWordOutput = output.toString(StandardCharsets.UTF_8);
            assertEquals(false, hiddenWordOutput.contains("cigar"), "default listing hides assigned word");

            output.reset();
            accounts.print(true);
            assertEquals(true, output.toString(StandardCharsets.UTF_8).contains("word: cigar"),
                    "word listing includes assigned word");
        } finally {
            System.setOut(originalOutput);
        }
    }

    private static void concurrentRegistrationCannotDuplicateAccounts() throws Exception {
        AccountList accounts = new AccountList();
        int workers = 12;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService registrations = Executors.newFixedThreadPool(workers);
        try {
            java.util.List<java.util.concurrent.Future<Boolean>> attempts = new java.util.ArrayList<>();
            for (int index = 0; index < workers; index++) {
                attempts.add(registrations.submit(() -> {
                    ready.countDown();
                    start.await();
                    return accounts.addIfAbsent(new Account("same-user", "password"));
                }));
            }
            if (!ready.await(5, TimeUnit.SECONDS))
                throw new AssertionError("Registration workers did not become ready.");
            start.countDown();
            int successes = 0;
            for (java.util.concurrent.Future<Boolean> attempt : attempts) {
                if (attempt.get(5, TimeUnit.SECONDS))
                    successes++;
            }
            assertEquals(1, successes, "successful concurrent registrations");
            assertEquals(1, accounts.size(), "stored duplicate accounts");
        } finally {
            registrations.shutdownNow();
            registrations.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static void accountStateSavesWithoutChangingItsFormat() throws Exception {
        Path directory = Files.createTempDirectory("wordle-state-test");
        Path database = directory.resolve("database.json");
        try {
            AccountList accounts = new AccountList();
            accounts.add(new Account("saved-user", "saved-password"));
            AccountStore.save(database, accounts);

            JsonObject json = JsonParser.parseString(Files.readString(database, StandardCharsets.UTF_8))
                    .getAsJsonArray().get(0).getAsJsonObject();
            assertEquals("saved-user", json.get("username").getAsString(), "saved username");
            assertEquals("saved-password", json.get("password").getAsString(), "saved password");
            try (Stream<Path> files = Files.list(directory)) {
                assertEquals(1L, files.count(), "temporary persistence files");
            }
        } finally {
            Files.deleteIfExists(database);
            Files.deleteIfExists(directory);
        }
    }

    private static void emptyAccountDatabaseLoadsAsEmpty() throws Exception {
        Path database = Files.createTempFile("wordle-empty-database", ".json");
        try {
            AccountList accounts = AccountStore.load(database.toFile());
            assertEquals(0, accounts.size(), "accounts from empty database");
            assertEquals(0L, Files.size(database), "unchanged empty database");
        } finally {
            Files.deleteIfExists(database);
        }
    }

    private static void newGamesOnlyResetTheRequestingPlayer() {
        AccountList accounts = new AccountList();
        accounts.add(new Account("first-player", "password"));
        accounts.add(new Account("second-player", "password"));
        accounts.login("first-player", 6, "cigar");
        accounts.login("second-player", 6, "stare");
        accounts.recordGuess("first-player");
        accounts.recordGuess("second-player");

        assertEquals(true, accounts.startNewGame("first-player", 6, "crane"),
                "start requesting player's new game");
        assertEquals(6, accounts.getGuesses("first-player"), "requesting player's guesses");
        assertEquals(5, accounts.getGuesses("second-player"), "other player's guesses");
        assertEquals("crane", accounts.getWord("first-player"), "requesting player's answer");
        assertEquals("stare", accounts.getWord("second-player"), "other player's answer");

        accounts.logout("second-player");
        assertEquals(false, accounts.startNewGame("second-player", 6, "cigar"),
                "reject refresh for a logged-out player");
        assertEquals(true, accounts.login("second-player", 6, null),
                "restore logged-out session");
        assertEquals("stare", accounts.getWord("second-player"), "preserve logged-out game");
        assertEquals(false, accounts.login("second-player", 6, null),
                "reject duplicate login for an active account");
    }

    private static void gameResultsRequireServerRecordedGuessState() {
        AccountList accounts = new AccountList();
        accounts.add(new Account("game-user", "password"));
        accounts.login("game-user", 2, "cigar");

        assertEquals(false, accounts.onWinning("game-user"), "reject unearned win");
        assertEquals(false, accounts.recordLoss("game-user"), "reject early loss");
        assertEquals(true, accounts.recordGuess("game-user"), "record first guess");
        assertEquals(true, accounts.markWinPending("game-user"), "mark winning guess pending");
        assertEquals(true, accounts.onWinning("game-user"), "confirm recorded win");
        assertEquals(false, accounts.onWinning("game-user"), "reject duplicate win");
        assertEquals(false, accounts.recordGuess("game-user"), "reject guess after result");

        assertEquals(true, accounts.startNewGame("game-user", 2, "crane"),
                "reset game after a recorded win");
        assertEquals(true, accounts.recordGuess("game-user"), "record loss-path guess");
        assertEquals(false, accounts.recordLoss("game-user"), "reject loss before limit");
        assertEquals(true, accounts.recordGuess("game-user"), "record final guess");
        assertEquals(true, accounts.recordLoss("game-user"), "confirm exhausted guesses");
        assertEquals(false, accounts.recordLoss("game-user"), "reject duplicate loss");
    }

    private static void assertEquals(Object expected, Object actual, String description) {
        if (!expected.equals(actual)) {
            throw new AssertionError(description + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void runGameManager(Socket socket, String clientId, Properties properties,
            AccountList accounts) {
        try {
            new GameManager(socket, clientId, properties, accounts).run();
        } catch (java.io.IOException exception) {
            throw new RuntimeException(exception);
        }
    }

    private static final class TestRpcClient {
        private final BufferedReader input;
        private final PrintWriter output;
        private long nextId;

        TestRpcClient(Socket socket) throws java.io.IOException {
            input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            output = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        }

        JsonObject call(String method, JsonObject params) throws java.io.IOException {
            long id = ++nextId;
            JsonObject request = new JsonObject();
            request.addProperty("jsonrpc", "2.0");
            request.addProperty("method", method);
            request.addProperty("id", id);
            request.add("params", params);
            JsonObject response = exchange(request.toString());
            if (!"2.0".equals(response.get("jsonrpc").getAsString())
                    || !new JsonPrimitive(id).equals(response.get("id"))) {
                throw new java.io.IOException("Mismatched JSON-RPC response.");
            }
            if (response.has("error")) {
                throw new java.io.IOException(response.getAsJsonObject("error").get("message").getAsString());
            }
            return response.getAsJsonObject("result");
        }

        JsonObject exchange(String request) throws java.io.IOException {
            output.println(request);
            if (output.checkError()) {
                throw new java.io.IOException("Could not write JSON-RPC test request.");
            }
            String line = input.readLine();
            if (line == null) {
                throw new java.io.IOException("Server disconnected.");
            }
            try {
                JsonElement response = JsonParser.parseString(line);
                if (!response.isJsonObject()) {
                    throw new java.io.IOException("Invalid JSON-RPC test response.");
                }
                return response.getAsJsonObject();
            } catch (JsonSyntaxException exception) {
                throw new java.io.IOException("Invalid JSON-RPC test response.", exception);
            }
        }
    }
}
