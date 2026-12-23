package src;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;

final class AccountStore {
    private AccountStore() {
    }

    static AccountList load(File file) throws IOException {
        AccountList accounts = new AccountList();
        if (file.createNewFile() || Files.size(file.toPath()) == 0)
            return accounts;

        try (JsonReader reader = new JsonReader(
                Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8))) {
            reader.beginArray();
            Gson gson = new Gson();
            while (reader.hasNext())
                accounts.add(gson.fromJson(reader, Account.class));
            reader.endArray();
        }
        return accounts;
    }

    static void save(Path database, AccountList accounts) throws IOException {
        String json;
        synchronized (accounts) {
            json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                    .toJson(accounts);
        }

        Path target = database.toAbsolutePath();
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, target.getFileName().toString(), ".tmp");
        boolean moved = false;
        try {
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved)
                Files.deleteIfExists(temporary);
        }
    }
}
