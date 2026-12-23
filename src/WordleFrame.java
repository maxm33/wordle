package src;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.font.GlyphVector;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;

import com.google.gson.JsonObject;

public class WordleFrame extends JFrame {
    private static final long serialVersionUID = 1L;
    private static final int WORD_LENGTH = 5;
    private static final Color GREEN = new Color(106, 170, 100);
    private static final Color YELLOW = new Color(201, 180, 88);
    private static final Color GRAY = new Color(120, 124, 126);
    private static final Color TILE_BORDER = new Color(211, 214, 218);
    private static final Color ICON_COLOR = new Color(86, 87, 88);
    private static final Font CLEAR_SANS_REGULAR = loadFont("/fonts/ClearSans-Regular.ttf");
    private static final Font CLEAR_SANS_BOLD = loadFont("/fonts/ClearSans-Bold.ttf");
    private static final Font FONT_AWESOME = loadFont("/fonts/fa-solid-900.ttf");

    private final JTextField usernameField = new JTextField(18);
    private final JPasswordField passwordField = new JPasswordField(18);
    private final JLabel authStatus = new JLabel("Connecting to the server...", SwingConstants.CENTER);
    private final JLabel gameStatus = new JLabel(" ", SwingConstants.CENTER);
    private final JPanel cards = new JPanel(new java.awt.CardLayout());
    private final JPanel board = new JPanel(new GridLayout(6, WORD_LENGTH, 5, 5));
    private final JLabel[][] tiles = new JLabel[6][WORD_LENGTH];
    private final Set<String> validWords = new HashSet<>();
    private final ArrayList<String> notifications = new ArrayList<>();
    private final Queue<String> incomingNotifications = new ConcurrentLinkedQueue<>();
    private final ArrayList<JButton> gameButtons = new ArrayList<>();
    private final Object networkLock = new Object();

    private JButton newGameButton;
    private Properties properties;
    private Socket socket;
    private GameProtocol.Client protocol;
    private ScheduledExecutorService connectionMonitor;
    private MulticastSocket multicastSocket;
    private NotificationReceiver notificationReceiver;
    private String username;
    private String currentGuess = "";
    private int guessesRemaining;
    private int guessLimit;
    private int row;
    private boolean loggedIn;
    private boolean busy;
    private volatile boolean connected;
    private boolean gameFinished;
    private boolean canShareWin;
    private boolean serverErrorDialogShowing;
    private volatile boolean closing;

    public WordleFrame() {
        super("Wordle - by maxm33");
        usernameField.setFont(CLEAR_SANS_REGULAR.deriveFont(16f));
        passwordField.setFont(CLEAR_SANS_REGULAR.deriveFont(16f));
        authStatus.setFont(CLEAR_SANS_REGULAR.deriveFont(14f));
        gameStatus.setFont(CLEAR_SANS_REGULAR.deriveFont(15f));
        gameStatus.setForeground(GRAY);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setResizable(false);
        setMinimumSize(new Dimension(420, 670));
        setSize(420, 670);
        setLocationRelativeTo(null);
        getContentPane().setBackground(Color.WHITE);

        cards.add(createLoginPanel(), "login");
        cards.add(createGamePanel(), "game");
        add(cards, BorderLayout.CENTER);
        installKeyboardBindings();
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent event) {
                closeApplication();
            }
        });

        request(() -> {
            loadConfiguration();
            openConnection();
            return GameProtocol.requireString(
                    protocol.call("clientId", GameProtocol.params()), "clientId");
        }, clientId -> {
            setTitle("Wordle [" + clientId + "] - by maxm33");
            connected = true;
            startConnectionMonitor();
            authStatus.setText("Log in or register to play.");
            updateControls();
        });
    }

    private JPanel createLoginPanel() {
        JPanel panel = new JPanel(new GridLayout(0, 1, 8, 8));
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createEmptyBorder(90, 48, 90, 48));

        JLabel title = new JLabel("WORDLE", SwingConstants.CENTER);
        title.setFont(CLEAR_SANS_BOLD.deriveFont(34f));
        JLabel subtitle = new JLabel("Guess the hidden five-letter word.", SwingConstants.CENTER);
        subtitle.setForeground(GRAY);
        subtitle.setFont(CLEAR_SANS_REGULAR.deriveFont(16f));
        panel.add(title);
        panel.add(subtitle);
        JLabel usernameLabel = new JLabel("Username");
        usernameLabel.setFont(CLEAR_SANS_REGULAR.deriveFont(15f));
        panel.add(usernameLabel);
        panel.add(usernameField);
        JLabel passwordLabel = new JLabel("Password");
        passwordLabel.setFont(CLEAR_SANS_REGULAR.deriveFont(15f));
        panel.add(passwordLabel);
        panel.add(passwordField);

        JPanel actions = new JPanel(new GridLayout(1, 2, 8, 0));
        actions.setBackground(Color.WHITE);
        JButton loginButton = new JButton("Log in");
        JButton registerButton = new JButton("Register");
        loginButton.setFont(CLEAR_SANS_BOLD.deriveFont(15f));
        registerButton.setFont(CLEAR_SANS_BOLD.deriveFont(15f));
        usernameField.addActionListener(event -> authenticate("login"));
        passwordField.addActionListener(event -> authenticate("login"));
        loginButton.addActionListener(event -> authenticate("login"));
        registerButton.addActionListener(event -> authenticate("register"));
        actions.add(loginButton);
        actions.add(registerButton);
        panel.add(actions);
        panel.add(authStatus);
        gameButtons.add(loginButton);
        gameButtons.add(registerButton);
        return panel;
    }

    private JPanel createGamePanel() {
        JPanel panel = new JPanel();
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createEmptyBorder(8, 20, 18, 20));
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Color.WHITE);
        setFixedSize(header, new Dimension(400, 44));
        header.setAlignmentX(CENTER_ALIGNMENT);
        JButton help = createIconButton("How to play", 0xf05a);
        help.addActionListener(event -> showHelp());
        JLabel title = new JLabel("WORDLE", SwingConstants.CENTER);
        title.setFont(CLEAR_SANS_BOLD.deriveFont(27f));
        newGameButton = createIconButton("New game", 0xf2f1);
        newGameButton.addActionListener(event -> refreshGame());
        header.add(help, BorderLayout.WEST);
        header.add(title, BorderLayout.CENTER);
        header.add(newGameButton, BorderLayout.EAST);
        panel.add(header);
        panel.add(Box.createVerticalStrut(8));

        JPanel statusSlot = new JPanel(new BorderLayout());
        statusSlot.setBackground(Color.WHITE);
        setFixedSize(statusSlot, new Dimension(300, 36));
        statusSlot.setAlignmentX(CENTER_ALIGNMENT);
        gameStatus.setHorizontalAlignment(SwingConstants.CENTER);
        statusSlot.add(gameStatus, BorderLayout.CENTER);
        panel.add(statusSlot);
        panel.add(Box.createVerticalStrut(8));

        board.setBackground(Color.WHITE);
        setFixedSize(board, new Dimension(300, 360));
        board.setAlignmentX(CENTER_ALIGNMENT);
        buildBoard();
        panel.add(board);
        panel.add(Box.createVerticalStrut(16));

        JPanel actions = new JPanel(new GridLayout(1, 4, 6, 0));
        actions.setBackground(Color.WHITE);
        setFixedSize(actions, new Dimension(240, 44));
        actions.setAlignmentX(CENTER_ALIGNMENT);
        JButton stats = createIconButton("Statistics", 0xf080);
        JButton shares = createIconButton("Notifications", 0xf0f3);
        JButton share = createIconButton("Share win", 0xf1e0);
        JButton logout = createIconButton("Log out", 0xf2f5);
        stats.addActionListener(event -> showStats());
        shares.addActionListener(event -> showNotifications());
        share.addActionListener(event -> shareLatestWin());
        logout.addActionListener(event -> logout());
        actions.add(stats);
        actions.add(shares);
        actions.add(share);
        actions.add(logout);
        panel.add(actions);
        gameButtons.add(newGameButton);
        gameButtons.add(stats);
        gameButtons.add(shares);
        gameButtons.add(share);
        gameButtons.add(logout);
        return panel;
    }

    private void buildBoard() {
        board.removeAll();
        for (int currentRow = 0; currentRow < tiles.length; currentRow++) {
            for (int column = 0; column < WORD_LENGTH; column++) {
                JLabel tile = new JLabel(" ", SwingConstants.CENTER);
                tile.setOpaque(true);
                tile.setBackground(Color.WHITE);
                tile.setForeground(Color.WHITE);
                tile.setFont(CLEAR_SANS_BOLD.deriveFont(30f));
                tile.setBorder(BorderFactory.createLineBorder(TILE_BORDER, 2));
                tiles[currentRow][column] = tile;
                board.add(tile);
            }
        }
        board.revalidate();
        board.repaint();
    }

    private JButton createIconButton(String accessibleName, int iconCodePoint) {
        JButton button = new JButton(new ImageIcon(renderIcon(iconCodePoint, accessibleName)));
        button.setForeground(ICON_COLOR);
        button.setToolTipText(accessibleName);
        button.getAccessibleContext().setAccessibleName(accessibleName);
        button.setPreferredSize(new Dimension(40, 40));
        button.setMinimumSize(new Dimension(40, 40));
        button.setFocusable(true);
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setOpaque(false);
        return button;
    }

    static BufferedImage renderIcon(int iconCodePoint, String accessibleName) {
        if (!FONT_AWESOME.canDisplay(iconCodePoint)) {
            throw new IllegalStateException("The bundled icon font does not contain " + accessibleName);
        }

        int imageSize = 32;
        Font iconFont = FONT_AWESOME.deriveFont(18f);
        BufferedImage image = new BufferedImage(imageSize, imageSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            GlyphVector glyph = iconFont.createGlyphVector(graphics.getFontRenderContext(),
                    new String(Character.toChars(iconCodePoint)));
            Rectangle bounds = glyph.getPixelBounds(graphics.getFontRenderContext(), 0, 0);
            float x = (imageSize - bounds.width) / 2f - bounds.x;
            float y = (imageSize - bounds.height) / 2f - bounds.y;
            graphics.setColor(ICON_COLOR);
            graphics.drawGlyphVector(glyph, x, y);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void setFixedSize(JComponent component, Dimension size) {
        component.setMinimumSize(size);
        component.setPreferredSize(size);
        component.setMaximumSize(size);
    }

    private static Font loadFont(String resourcePath) {
        try (InputStream fontStream = WordleFrame.class.getResourceAsStream(resourcePath)) {
            if (fontStream == null)
                throw new IOException("Missing font resource: " + resourcePath);
            return Font.createFont(Font.TRUETYPE_FONT, fontStream);
        } catch (IOException | java.awt.FontFormatException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private void installKeyboardBindings() {
        for (int keyCode = KeyEvent.VK_A; keyCode <= KeyEvent.VK_Z; keyCode++) {
            String letter = String.valueOf((char) ('A' + keyCode - KeyEvent.VK_A));
            bindKey(keyCode, letter);
        }
        bindKey(KeyEvent.VK_ENTER, "ENTER");
        bindKey(KeyEvent.VK_BACK_SPACE, "BACKSPACE");
    }

    private void bindKey(int keyCode, String actionName) {
        getRootPane().getInputMap(JPanel.WHEN_IN_FOCUSED_WINDOW).put(
                javax.swing.KeyStroke.getKeyStroke(keyCode, 0), actionName);
        getRootPane().getActionMap().put(actionName, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                handleInput(actionName);
            }
        });
    }

    private void handleInput(String key) {
        if (key.equals("ENTER") && !loggedIn) {
            authenticate("login");
            return;
        }
        if (!loggedIn || busy || gameFinished || guessesRemaining <= 0 || row >= tiles.length)
            return;
        if (key.equals("ENTER")) {
            submitGuess();
        } else if (key.equals("BACKSPACE")) {
            if (!currentGuess.isEmpty())
                currentGuess = currentGuess.substring(0, currentGuess.length() - 1);
            renderCurrentGuess();
        } else if (key.length() == 1 && key.charAt(0) >= 'A' && key.charAt(0) <= 'Z'
                && currentGuess.length() < WORD_LENGTH) {
            currentGuess += key;
            renderCurrentGuess();
        }
    }

    private void renderCurrentGuess() {
        for (int column = 0; column < WORD_LENGTH; column++) {
            JLabel tile = tiles[row][column];
            tile.setText(column < currentGuess.length() ? currentGuess.substring(column, column + 1) : " ");
            tile.setForeground(Color.BLACK);
            tile.setBorder(BorderFactory.createLineBorder(
                    column < currentGuess.length() ? GRAY : TILE_BORDER, 2));
        }
    }

    private void submitGuess() {
        if (currentGuess.length() != WORD_LENGTH) {
            gameStatus.setText("Enter all five letters.");
            return;
        }
        String guess = currentGuess.toLowerCase();
        if (!validWords.contains(guess)) {
            gameStatus.setText("That word is not in the word list.");
            return;
        }

        request(() -> {
            JsonObject guessParams = GameProtocol.params();
            guessParams.addProperty("word", guess);
            JsonObject response = protocol.call("guess", guessParams);
            int remaining = response.get("guessesRemaining").getAsInt();
            boolean won = response.get("won").getAsBoolean();
            return new GuessResult(guess, response.get("feedback").getAsString(), remaining, won);
        }, this::showGuessResult);
    }

    private void showGuessResult(GuessResult result) {
        char[] feedback = parseFeedback(result.hint);
        busy = true;
        updateControls();
        guessesRemaining = result.guessesRemaining;
        currentGuess = "";
        for (int column = 0; column < WORD_LENGTH; column++) {
            final int index = column;
            javax.swing.Timer timer = new javax.swing.Timer(column * 180, null);
            timer.addActionListener(event -> {
                timer.stop();
                char outcome = feedback[index];
                tiles[row][index].setBackground(colorFor(outcome));
                tiles[row][index].setBorder(BorderFactory.createLineBorder(colorFor(outcome), 2));
                tiles[row][index].setForeground(Color.WHITE);
                if (index == WORD_LENGTH - 1)
                    finishGuess(result);
            });
            timer.setInitialDelay(column * 180);
            timer.setRepeats(false);
            timer.start();
        }
    }

    private char[] parseFeedback(String hint) {
        String[] values = hint.trim().split("\\s+");
        if (values.length != WORD_LENGTH)
            throw new IllegalStateException("Invalid feedback from game server.");
        char[] result = new char[WORD_LENGTH];
        for (int index = 0; index < WORD_LENGTH; index++) {
            String value = values[index];
            if (value.length() != 1
                    || (value.charAt(0) != '+' && value.charAt(0) != '?' && value.charAt(0) != 'X')) {
                throw new IllegalStateException("Invalid feedback from game server.");
            }
            result[index] = value.charAt(0);
        }
        return result;
    }

    private Color colorFor(char result) {
        return switch (result) {
            case '+' -> GREEN;
            case '?' -> YELLOW;
            default -> GRAY;
        };
    }

    private void finishGuess(GuessResult result) {
        busy = false;
        row++;
        if (result.won) {
            gameFinished = true;
            canShareWin = true;
            gameStatus.setText("Correct!");
            int answer = JOptionPane.showConfirmDialog(
                    this, "Share your answer and guess count with other players?", "Share win",
                    JOptionPane.YES_NO_OPTION);
            if (answer == JOptionPane.YES_OPTION)
                sendShare();
        } else if (guessesRemaining == 0) {
            gameFinished = true;
            gameStatus.setText("No guesses left. Select New game to play again.");
            JOptionPane.showMessageDialog(this, "Game over. Select New game to play again.");
        } else {
            gameStatus.setText(remainingGuessesMessage(guessesRemaining));
        }
        updateControls();
    }

    private void authenticate(String action) {
        String name = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());
        if (name.isEmpty() || password.isBlank()) {
            authStatus.setText("Enter a username and password.");
            return;
        }
        if (name.contains(",") || password.contains(",")) {
            authStatus.setText("Commas are not allowed in usernames or passwords.");
            return;
        }
        request(() -> {
            JsonObject params = GameProtocol.params();
            params.addProperty("username", name);
            params.addProperty("password", password);
            JsonObject response = protocol.call(action, params);
            String message = response.get("message").getAsString();
            if (action.equals("register"))
                return new AuthResult(message, false, null);
            boolean success = response.get("success").getAsBoolean();
            if (!success)
                return new AuthResult(message, false, null);
            username = name;
            try {
                joinMulticast();
                JsonObject info = requestGameInfo();
                return new AuthResult(message, true, info);
            } catch (IOException exception) {
                try {
                    protocol.call("logout", GameProtocol.params());
                } catch (IOException logoutException) {
                    exception.addSuppressed(logoutException);
                } finally {
                    closeNetwork();
                }
                throw exception;
            }
        }, result -> {
            authStatus.setText(result.message);
            if (!result.success)
                return;
            loggedIn = true;
            guessesRemaining = result.info.get("guessesRemaining").getAsInt();
            gameFinished = result.info.get("solved").getAsBoolean() || guessesRemaining == 0;
            row = guessLimit - guessesRemaining;
            currentGuess = "";
            canShareWin = result.info.get("solved").getAsBoolean();
            buildBoard();
            updateGameStatus();
            showCard("game");
            updateControls();
        });
    }

    private void refreshGame() {
        if (row == 0)
            return;
        request(() -> {
            return protocol.call("refresh", GameProtocol.params());
        }, info -> {
            guessesRemaining = info.get("guessesRemaining").getAsInt();
            gameFinished = info.get("solved").getAsBoolean() || guessesRemaining == 0;
            row = 0;
            currentGuess = "";
            canShareWin = info.get("solved").getAsBoolean();
            buildBoard();
            updateGameStatus();
            updateControls();
        });
    }

    private JsonObject requestGameInfo() throws IOException {
        return protocol.call("info", GameProtocol.params());
    }

    private void updateGameStatus() {
        if (gameFinished && guessesRemaining > 0) {
            gameStatus.setText("You solved it. Select New game to play again.");
        } else if (guessesRemaining == 0) {
            gameStatus.setText("No guesses left. Select New game to play again.");
        } else {
            gameStatus.setText(remainingGuessesMessage(guessesRemaining));
        }
    }

    private void showStats() {
        request(() -> {
            return protocol.call("stats", GameProtocol.params());
        }, stats -> {
            double matches = stats.get("matches").getAsDouble();
            double wins = stats.get("wins").getAsDouble();
            String percentage = matches == 0 ? "0" : String.format("%.2f", wins * 100 / matches);
            String text = String.format(
                    "Games played: %s%nWins: %s%nWin rate: %s%%%nCurrent win streak: %s%nLongest win streak: %s%nAverage guesses per win: %s",
                    stats.get("matches").getAsString(), stats.get("wins").getAsString(), percentage,
                    stats.get("currentWinStreak").getAsString(), stats.get("maxWinStreak").getAsString(),
                    wins == 0 ? "No wins yet" : stats.get("averageTries").getAsString());
            JOptionPane.showMessageDialog(this, text, username + "'s stats", JOptionPane.INFORMATION_MESSAGE);
        });
    }

    private void showNotifications() {
        String notification;
        while ((notification = incomingNotifications.poll()) != null)
            notifications.add(notification.trim());
        if (notifications.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No notifications received yet.", "Notifications",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String text = String.join(System.lineSeparator(), notifications);
        notifications.clear();
        JTextArea message = new JTextArea(text, 12, 40);
        message.setEditable(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(this, new JScrollPane(message), "Notifications",
                JOptionPane.INFORMATION_MESSAGE);
    }

    private void shareLatestWin() {
        if (!canShareWin) {
            gameStatus.setText("No win is available to share.");
            return;
        }
        sendShare();
    }

    private void sendShare() {
        request(() -> {
            protocol.call("share", GameProtocol.params());
            return null;
        }, ignored -> gameStatus.setText("Win sent to other players."));
    }

    private void showHelp() {
        JOptionPane.showMessageDialog(this,
                "Find the hidden five-letter word in " + guessLimit
                        + (guessLimit == 1 ? " guess." : " guesses.")
                        + " Green: correct letter and position. Yellow: in the word, wrong position. Gray: not in the word.",
                "How to play", JOptionPane.INFORMATION_MESSAGE);
    }

    private String remainingGuessesMessage(int remaining) {
        return remaining + (remaining == 1 ? " guess left." : " guesses left.");
    }

    private void logout() {
        request(() -> {
            JsonObject response = protocol.call("logout", GameProtocol.params());
            closeMulticast();
            return response.get("message").getAsString();
        }, response -> {
            loggedIn = false;
            connected = true;
            authStatus.setText(response);
            canShareWin = false;
            showCard("login");
            updateControls();
        });
    }

    private void closeApplication() {
        if (closing)
            return;
        closing = true;
        try {
            closeNetwork();
        } catch (IOException exception) {
            System.err.println("Could not close the server connection: " + exception.getMessage());
        } finally {
            dispose();
        }
    }

    private void closeNetwork() throws IOException {
        loggedIn = false;
        connected = false;
        Socket clientSocket;
        ScheduledExecutorService monitor;
        synchronized (networkLock) {
            protocol = null;
            clientSocket = socket;
            socket = null;
            monitor = connectionMonitor;
            connectionMonitor = null;
        }
        if (monitor != null)
            monitor.shutdownNow();
        closeMulticast();
        if (clientSocket != null && !clientSocket.isClosed())
            clientSocket.close();
    }

    private void startConnectionMonitor() {
        synchronized (networkLock) {
            if (closing || protocol == null || connectionMonitor != null)
                return;
            connectionMonitor = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "wordle-server-connection-monitor");
                thread.setDaemon(true);
                return thread;
            });
            connectionMonitor.scheduleWithFixedDelay(
                    this::checkServerConnection, 5, 5, TimeUnit.SECONDS);
        }
    }

    private void checkServerConnection() {
        if (!connected || closing)
            return;
        GameProtocol.Client activeProtocol;
        synchronized (networkLock) {
            activeProtocol = protocol;
        }
        if (activeProtocol == null)
            return;
        try {
            activeProtocol.call("ping", GameProtocol.params());
        } catch (IOException exception) {
            SwingUtilities.invokeLater(() -> {
                if (isServerConnectionFailure(connected, exception)) {
                    showRequestError(exception);
                }
            });
        }
    }

    private void closeMulticast() {
        MulticastSocket notificationsSocket;
        NotificationReceiver receiver;
        synchronized (networkLock) {
            notificationsSocket = multicastSocket;
            multicastSocket = null;
            receiver = notificationReceiver;
            notificationReceiver = null;
        }
        if (receiver != null)
            receiver.stop_1();
        if (notificationsSocket != null && !notificationsSocket.isClosed())
            notificationsSocket.close();
    }

    private void loadConfiguration() throws IOException {
        properties = new Properties();
        try (FileReader config = new FileReader("files/.config")) {
            properties.load(config);
        }
        guessLimit = Integer.parseInt(properties.getProperty("guessLimit"));
        try (BufferedReader words = new BufferedReader(
                new FileReader(properties.getProperty("dictionary"), StandardCharsets.UTF_8))) {
            String word;
            while ((word = words.readLine()) != null) {
                String normalized = word.trim().toLowerCase();
                if (normalized.matches("[a-z]{5}"))
                    validWords.add(normalized);
            }
        }
        if (validWords.isEmpty())
            throw new IOException("The game word list is empty.");
    }

    private void openConnection() throws IOException {
        Socket newSocket = new Socket(properties.getProperty("address"),
                Integer.parseInt(properties.getProperty("port")));
        newSocket.setSoTimeout(10000);
        GameProtocol.Client newProtocol = new GameProtocol.Client(newSocket.getInputStream(),
                newSocket.getOutputStream());
        synchronized (networkLock) {
            if (closing) {
                newSocket.close();
                throw new IOException("The client is closing.");
            }
            socket = newSocket;
            protocol = newProtocol;
        }
    }

    private void joinMulticast() throws IOException {
        int port = Integer.parseInt(properties.getProperty("port_multicast"));
        MulticastSocket newSocket = new MulticastSocket(port);
        boolean registered = false;
        try {
            newSocket.setSoTimeout(Integer.parseInt(properties.getProperty("receive_timeout")));
            newSocket.setTimeToLive(Integer.parseInt(properties.getProperty("time_to_live")));
            newSocket.joinGroup(new InetSocketAddress(
                    InetAddress.getByName(properties.getProperty("address_multicast")), port), null);
            NotificationReceiver receiver = new NotificationReceiver(incomingNotifications, newSocket);
            synchronized (networkLock) {
                if (closing)
                    throw new IOException("The client is closing.");
                multicastSocket = newSocket;
                notificationReceiver = receiver;
                receiver.start();
                registered = true;
            }
        } finally {
            if (!registered)
                newSocket.close();
        }
    }

    private <T> void request(Callable<T> action, Consumer<T> onSuccess) {
        if (busy || closing)
            return;
        busy = true;
        updateControls();
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return action.call();
            }

            @Override
            protected void done() {
                busy = false;
                if (closing)
                    return;
                try {
                    onSuccess.accept(get());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showRequestError(exception);
                } catch (ExecutionException exception) {
                    showRequestError(exception.getCause());
                } finally {
                    updateControls();
                }
            }
        }.execute();
    }

    private void showRequestError(Throwable error) {
        String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        boolean closeAfterAcknowledgement = isServerConnectionFailure(connected, error);
        if (closeAfterAcknowledgement && serverErrorDialogShowing)
            return;
        if (closeAfterAcknowledgement)
            serverErrorDialogShowing = true;
        if (closeAfterAcknowledgement)
            System.err.println("Server connection failed: " + detail);
        authStatus.setText(detail);
        gameStatus.setText(detail);
        if (!loggedIn)
            showCard("login");
        JOptionPane.showMessageDialog(this, detail, "Error", JOptionPane.ERROR_MESSAGE);
        if (closeAfterAcknowledgement)
            closeApplication();
    }

    static boolean isServerConnectionFailure(boolean connected, Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.net.ConnectException)
                return true;
        }
        return connected && error instanceof IOException && !(error instanceof GameProtocol.RpcException);
    }

    private void updateControls() {
        for (JButton button : gameButtons) {
            if (button.getText().equals("Log in") || button.getText().equals("Register")) {
                button.setEnabled(!busy && connected);
            } else if (button == newGameButton) {
                button.setEnabled(!busy && loggedIn && row > 0);
            } else {
                button.setEnabled(!busy && loggedIn);
            }
        }
        usernameField.setEnabled(!busy && !loggedIn);
        passwordField.setEnabled(!busy && !loggedIn);
    }

    private void showCard(String card) {
        ((java.awt.CardLayout) cards.getLayout()).show(cards, card);
        cards.revalidate();
        cards.repaint();
    }

    private static final class GuessResult {
        private final String hint;
        private final int guessesRemaining;
        private final boolean won;

        private GuessResult(String word, String hint, int guessesRemaining, boolean won) {
            this.hint = hint;
            this.guessesRemaining = guessesRemaining;
            this.won = won;
        }
    }

    private static final class AuthResult {
        private final String message;
        private final boolean success;
        private final JsonObject info;

        private AuthResult(String message, boolean success, JsonObject info) {
            this.message = message;
            this.success = success;
            this.info = info;
        }
    }

}
