package ru.interview.trainer.catalog;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class MaterialStorage {

    public static final int MAX_CHARACTERS = 20_000;
    private static final Logger LOG = LoggerFactory.getLogger(MaterialStorage.class);
    private static final int MAX_BYTES = MAX_CHARACTERS * 4;
    private static final Pattern LOCAL_KEY = Pattern.compile("[a-f0-9-]{36}\\.txt");
    private static final Pattern DEMO_KEY = Pattern.compile("demo/[a-z0-9-]+\\.txt");

    private final Path directory;

    public MaterialStorage(@Value("${APP_MATERIALS_DIR:./var/materials}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    public String read(String key) {
        try {
            if (DEMO_KEY.matcher(key).matches()) {
                try (var stream = new ClassPathResource("materials/" + key).getInputStream()) {
                    return readText(stream);
                }
            }
            if (!LOCAL_KEY.matcher(key).matches()) {
                throw new IOException("Недопустимый ключ материала");
            }
            try (var channel = Files.newByteChannel(directory.resolve(key),
                    StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                 var stream = Channels.newInputStream(channel)) {
                return readText(stream);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Файл материала недоступен", failure);
        }
    }

    public String write(String text) {
        String key = UUID.randomUUID() + ".txt";
        Path file = directory.resolve(key);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Запись материала требует транзакции");
        }
        try {
            Files.createDirectories(directory);
            Files.createFile(file);
            // Register cleanup after creation so a collision never removes an existing file.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        remove(file);
                    }
                }
            });
            Files.writeString(file, text, StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            return key;
        } catch (IOException failure) {
            throw new UncheckedIOException("Не удалось сохранить файл материала", failure);
        }
    }

    private static String readText(InputStream stream) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new IOException("Превышен размер файла материала");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void remove(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException failure) {
            LOG.warn("Не удалось удалить несохранённый файл материала {}", file.getFileName(), failure);
        }
    }
}
