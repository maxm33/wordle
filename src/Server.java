package src;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class Server {
  private static final String CLIENT_ID_CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  private static final SecureRandom CLIENT_ID_RANDOM = new SecureRandom();
  public static BufferedReader stdin = new BufferedReader(new InputStreamReader(System.in));

  static String generateClientId() {
    char[] id = new char[6];
    for (int index = 0; index < id.length; index++)
      id[index] = CLIENT_ID_CHARACTERS.charAt(CLIENT_ID_RANDOM.nextInt(CLIENT_ID_CHARACTERS.length()));
    return new String(id);
  }

  static String createClientId(Set<String> activeClientIds) {
    String id;
    do {
      id = generateClientId();
    } while (!activeClientIds.add(id));
    return id;
  }

  static String generateWord(String dictionary) throws IOException {
    long lineCount;
    try (Stream<String> counting_lines = Files.lines(Paths.get(dictionary))) {
      lineCount = counting_lines.count();
    }
    if (lineCount == 0)
      throw new IOException("The game word list is empty.");
    long selectedLine = ThreadLocalRandom.current().nextLong(lineCount);
    try (Stream<String> selecting_lines = Files.lines(Paths.get(dictionary))) {
      return selecting_lines.skip(selectedLine)
          .findFirst()
          .orElseThrow(() -> new IOException("Could not choose a game word."));
    }
  }

  public static void main(String[] args) throws Exception {
    // loading properties
    Properties prop = new Properties();
    try (FileReader config = new FileReader("files/.config")) {
      prop.load(config);
    }
    // setup server params
    int port = Integer.parseInt(prop.getProperty("port"));
    int timeoutAccept = Integer.parseInt(prop.getProperty("accept_timeout"));

    ExecutorService threadpool;
    try (ServerSocket server = new ServerSocket(port) // request/response connection
    ) {
      server.setSoTimeout(timeoutAccept); // timeout accept()
      threadpool = Executors.newCachedThreadPool();
      AccountList accountList;

      // restore all accounts data, if any
      File file = new File("files/database.json");
      accountList = AccountStore.load(file);

      // starting the user input reader
      AtomicBoolean guard = new AtomicBoolean(true);
      InputReader inputReader = new InputReader(accountList, guard);
      System.out.println("Server is running...\n");
      System.out.println("Available commands:");
      System.out.println("  savestate - Save account data.");
      System.out.println("  printlist [-word] - Print account state; Option -word includes assigned words.");
      System.out.println("  shutdown  - Stop the server after y/n confirmation.\n");
      inputReader.start();

      // to manage the connection with threads in pool
      Set<Socket> activeSockets = ConcurrentHashMap.newKeySet();
      Set<String> activeClientIds = ConcurrentHashMap.newKeySet();
      while (guard.get()) {
        try {
          Socket socket = server.accept(); // waiting new players to connect
          String clientId = createClientId(activeClientIds);
          activeSockets.add(socket);
          threadpool.execute(() -> {
            try (Socket client = socket) {
              new GameManager(client, clientId, prop, accountList).run();
            } catch (IOException exception) {
              System.err.println("Could not close client " + clientId + ": " + exception.getMessage());
            } finally {
              activeSockets.remove(socket);
              activeClientIds.remove(clientId);
            }
          });
          System.out.println("Client " + clientId + " connected!");
        } catch (SocketTimeoutException so) {
        }
      }
      stdin.close();
      for (Socket socket : activeSockets) {
        try {
          socket.close();
        } catch (IOException exception) {
          System.err.println("Could not close active client socket: " + exception.getMessage());
        }
      }
    }

    threadpool.shutdown();
    if (!threadpool.awaitTermination(10, TimeUnit.SECONDS))
      threadpool.shutdownNow();
    System.out.println("Server is offline.");
  }
}