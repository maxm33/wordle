package src;

import java.util.ArrayList;

public class TemporaryList extends ArrayList<TemporaryData> {
    private static final long serialVersionUID = 1L;

    @Override
    public synchronized boolean add(TemporaryData data) {
        return super.add(data);
    }

    public synchronized int getIndex(String username) {
        for (int i = 0; i < this.size(); i++)
            if (this.get(i).username.contentEquals(username))
                return i;
        return -1;
    }

    public synchronized int getGuesses(String username) {
        for (TemporaryData x : this)
            if (x.username.contentEquals(username))
                return x.guesses;
        return -1;
    }

    public synchronized boolean login(String username, int guessLimit, String word) {
        int index = getIndex(username);
        if (index == -1) {
            add(new TemporaryData(username, guessLimit, word));
            return true;
        }
        TemporaryData data = get(index);
        if (data.isLogged)
            return false;
        data.isLogged = true;
        return true;
    }

    public synchronized String getWord(String username) {
        int index = getIndex(username);
        return index == -1 ? null : get(index).word;
    }

    public synchronized boolean startNewGame(String username, int guessLimit, String word) {
        int index = getIndex(username);
        if (index == -1 || !get(index).isLogged)
            return false;
        TemporaryData data = get(index);
        data.word = word;
        data.guesses = guessLimit;
        data.isGuessed = false;
        data.winPending = false;
        data.resultRecorded = false;
        return true;
    }

    public synchronized boolean logout(String username) {
        int index = getIndex(username);
        if (index == -1 || !get(index).isLogged)
            return false;
        get(index).isLogged = false;
        return true;
    }

    public synchronized boolean recordGuess(String username) {
        int index = getIndex(username);
        if (index == -1)
            return false;
        TemporaryData data = this.get(index);
        if (data.guesses <= 0 || data.isGuessed || data.winPending || data.resultRecorded)
            return false;
        data.guesses--;
        return true;
    }

    public synchronized boolean markWinPending(String username) {
        int index = getIndex(username);
        if (index == -1)
            return false;
        TemporaryData data = this.get(index);
        if (data.winPending || data.isGuessed || data.resultRecorded)
            return false;
        data.winPending = true;
        return true;
    }

    public synchronized boolean hasGuessed(String username) {
        for (TemporaryData x : this)
            if (x.username.contentEquals(username))
                return x.isGuessed;
        return false;
    }

    public synchronized boolean onWinning(String username) {
        int index = getIndex(username);
        if (index == -1)
            return false;
        TemporaryData data = this.get(index);
        if (!data.winPending || data.resultRecorded)
            return false;
        data.winPending = false;
        data.isGuessed = true;
        data.resultRecorded = true;
        return true;
    }

    public synchronized boolean onLosing(String username) {
        int index = getIndex(username);
        if (index == -1)
            return false;
        TemporaryData data = this.get(index);
        if (data.guesses != 0 || data.isGuessed || data.winPending || data.resultRecorded)
            return false;
        data.resultRecorded = true;
        return true;
    }

    public synchronized void print() {
        System.out.println("-----------------------------------------");
        for (TemporaryData x : this)
            System.out.printf(
                    "username: %s - isLogged: %s - isGuessed: %s - guesses: %s\n",
                    x.username,
                    x.isLogged,
                    x.isGuessed,
                    x.guesses);
        System.out.println("-----------------------------------------");
    }
}