package com.erp.erp_cloud.service.billing.secrets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * FE paso 5.3 B, development only: one file per secret in a folder OUTSIDE the repository
 * (app.billing.secrets.local-dir, e.g. C:\\work\\fe-spike\\secrets\\zoru). Never used in the cloud.
 */
public class LocalDirectorySecretStore implements BillingSecretStore {

    private final Path dir;

    public LocalDirectorySecretStore(Path dir) {
        this.dir = dir.toAbsolutePath().normalize();
    }

    @Override
    public byte[] read(String name) {
        BillingSecretNames.requireValid(name);
        try {
            return Files.readAllBytes(dir.resolve(name));
        } catch (NoSuchFileException e) {
            throw new BillingSecretException("No existe el secreto " + name + ".", true, null);
        } catch (IOException e) {
            throw new BillingSecretException("No se pudo leer el secreto " + name + ".", false, e);
        }
    }

    @Override
    public void write(String name, byte[] value) {
        BillingSecretNames.requireValid(name);
        try {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, name, ".tmp");
            Files.write(tmp, value);
            Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new BillingSecretException("No se pudo guardar el secreto " + name + ".", false, e);
        }
    }
}
