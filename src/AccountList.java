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
        System.out.println("*****************************************");
        for (Account x : this)
            System.out.printf(
                    "username: %s - matches: %s - wins: %s - curWS: %s - maxWS: %s - avgtries: %s\n",
                    x.username,
                    x.numberOfMatches,
                    x.numberOfWins,
                    x.currentWinStreak,
                    x.maxWinStreak,
                    x.averageTries);
        System.out.println("*****************************************");
    }
}