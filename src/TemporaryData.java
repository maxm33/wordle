package src;

class TemporaryData {
    public String username;
    public String word;
    public boolean isLogged = true, isGuessed = false;
    public boolean winPending = false, resultRecorded = false;
    public int guesses;

    public TemporaryData(String username, int guessLimit, String word) {
        this.username = username;
        this.guesses = guessLimit;
        this.word = word;
    }
}
