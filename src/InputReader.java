package src;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

public class InputReader extends Thread {
    private final File file = new File("files/database.json");
    private final BufferedReader stdin = Server.stdin;
    private final AccountList alist;
    private final TemporaryList tlist;
    private final AtomicBoolean guard;

    public InputReader(AccountList alist, TemporaryList tlist, AtomicBoolean guard) {
        this.alist = alist;
        this.tlist = tlist;
        this.guard = guard;
    }

    @Override
    public void run() {
        String message;
        try {
            while (true) {
                message = stdin.readLine();
                if (message == null)
                    return;

                switch (message) {
                    case "savestate" -> {
                        System.out.println("Saving server state...");
                        try {
                            AccountStore.save(file.toPath(), alist);
                            System.out.println("Done.");
                        } catch (IOException exception) {
                            System.err.println("Could not save server state: " + exception.getMessage());
                        }
                    }

                    case "shutdown" -> {
                        System.out.println("Every progress not saved will be lost. Continue? y/n");

                        message = stdin.readLine();
                        if (message == null)
                            return;

                        if (message.contentEquals("y")) {
                            try (stdin) {
                                System.out.println("Shutting down server...");
                                guard.set(false);
                            }
                        } else
                            System.out.println("Aborted.");
                    }
                    case "printlist" -> {
                        tlist.print();
                        alist.print();
                    }
                    default -> System.err.println("ERROR - Invalid action.");
                }
            }
        } catch (IOException exception) {
            System.err.println("Server console input failed: " + exception.getMessage());
        }
    }

}
