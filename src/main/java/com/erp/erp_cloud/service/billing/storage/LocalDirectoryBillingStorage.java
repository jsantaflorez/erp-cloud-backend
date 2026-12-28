package com.erp.erp_cloud.service.billing.storage;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/** FE, development only: billing files in a local folder outside the repository (app.billing.storage.local-dir). */
public class LocalDirectoryBillingStorage implements BillingStorage {

    private final Path root;

    public LocalDirectoryBillingStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void put(long companyId, String path, byte[] content, String contentType) {
        Path file = resolve(companyId, path);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, content, java.nio.file.StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException e) {
            throw new BillingStorageException("El archivo ya existe: " + path + ".", false, null);
        } catch (IOException e) {
            throw new BillingStorageException("No se pudo guardar " + path + ".", false, e);
        }
    }

    @Override
    public byte[] get(long companyId, String path) {
        try {
            return Files.readAllBytes(resolve(companyId, path));
        } catch (NoSuchFileException e) {
            throw new BillingStorageException("No existe el archivo " + path + ".", true, null);
        } catch (IOException e) {
            throw new BillingStorageException("No se pudo leer " + path + ".", false, e);
        }
    }

    private Path resolve(long companyId, String path) {
        BillingStoragePaths.requireOwned(companyId, path);
        Path file = root.resolve(path).normalize();
        if (!file.startsWith(root)) throw new BillingStorageException("Ruta de archivo invalida.", false, null);
        return file;
    }
}
