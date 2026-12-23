package src;

import java.util.ArrayList;

public class AccountList extends ArrayList<Account> {
    private static final long serialVersionUID = 1L;

    @Override
    public synchronized boolean add(Account account) {
        return super.add(account);
    }

    public synchronized boolean addIfAbsent(Account account) {
        if (getIndex(account.username) != -1)
            return false;
        add(account);
        return true;
    }

    public synchronized boolean isRegistered(String username, String password) {
        for (Account x : this)
            if (x.username.contentEquals(username) && x.password.contentEquals(password))
                return true;
        return false;
    }

    public synchronized int getIndex(String username) {
        for (int i = 0; i < this.size(); i++)
            if (this.get(i).username.contentEquals(username))
                return i;
        return -1;
    }

    public synchronized Account getAccount(String username) {
        for (Account x : this)
            if (x.username.contentEquals(username))
                return x;
        return null;
    }

    public synchronized boolean login(String username, int guessLimit, String word) {
        Account account = getAccount(username);
        if (account == null || account.isLogged)
            return false;
        if (account.word == null) {
            if (word == null)
                return false;
            account.word = word;
            account.guesses = guessLimit;
        }
        account.isLogged = true;
        return true;
    }

    public synchronized boolean logout(String username) {
        Account account = getAccount(username);
        if (account == null || !account.isLogged)
            return false;
        account.isLogged = false;
        return true;
    }

    public synchronized String getWord(String username) {
        Account account = getAccount(username);
        return account == null ? null : account.word;
    }

    public synchronized int getGuesses(String username) {
        Account account = getAccount(username);
        return account == null ? -1 : account.guesses;
    }

    public synchronized boolean startNewGame(String username, int guessLimit, String word) {
        Account account = getAccount(username);
        if (account == null || !account.isLogged)
            return false;
        account.word = word;
        account.guesses = guessLimit;
        account.isGuessed = false;
        account.winPending = false;
        account.resultRecorded = false;
        return true;
    }

    public synchronized boolean recordGuess(String username) {
        Account account = getAccount(username);
        if (account == null || account.guesses <= 0 || account.isGuessed
                || account.winPending || account.resultRecorded)
            return false;
        account.guesses--;
        return true;
    }

    public synchronized boolean markWinPending(String username) {
        Account account = getAccount(username);
        if (account == null || account.winPending || account.isGuessed || account.resultRecorded)
            return false;
        account.winPending = true;
        return true;
    }

    public synchronized boolean hasGuessed(String username) {
        Account account = getAccount(username);
        return account != null && account.isGuessed;
    }

    public synchronized boolean onWinning(String username) {
        Account account = getAccount(username);
        if (account == null || !account.winPending || account.resultRecorded)
            return false;
        account.winPending = false;
        account.isGuessed = true;
        account.resultRecorded = true;
        return true;
    }

    public synchronized boolean recordLoss(String username) {
        Account account = getAccount(username);
        if (account == null || account.guesses != 0 || account.isGuessed
                || account.winPending || account.resultRecorded)
            return false;
        account.resultRecorded = true;
        return true;
    }

    public synchronized void onWinning(String username, int tries) {
        int index = getIndex(username);
        if (index != -1) {
            Account x = this.get(index);
            x.currentWinStreak++;
            x.numberOfMatches++;
            if (x.currentWinStreak >= x.maxWinStreak)
                x.maxWinStreak = x.currentWinStreak;
            if (x.numberOfWins != 0) {
                x.averageTries = ((x.averageTries * x.numberOfWins) + tries) / (x.numberOfWins + 1);
                x.averageTries *= 100;
                x.averageTries = Math.round(x.averageTries);
                x.averageTries /= 100;
            } else
                x.averageTries = tries;
            x.numberOfWins++;
        }
    }

    public synchronized void onLosing(String username) {
        int index = getIndex(username);
        if (index != -1) {
            Account x = this.get(index);
            x.numberOfMatches++;
            x.currentWinStreak = 0;
        }
    }

    public synchronized void print() {
        print(false);
    }

    public synchronized void print(boolean showWords) {
        System.out.println("*****************************************");
        for (Account x : this) {
            String word = showWords ? " - word: " + (x.word == null ? "(none)" : x.word) : "";
            System.out.printf(
                    "username: %s - isLogged: %s - isGuessed: %s - guesses: %s"
                            + " - matches: %s - wins: %s - curWS: %s - maxWS: %s - avgtries: %s%s\n",
                    x.username,
                    x.isLogged,
                    x.isGuessed,
                    x.guesses,
                    x.numberOfMatches,
                    x.numberOfWins,
                    x.currentWinStreak,
                    x.maxWinStreak,
                    x.averageTries,
                    word);
        }
        System.out.println("*****************************************");
    }
}