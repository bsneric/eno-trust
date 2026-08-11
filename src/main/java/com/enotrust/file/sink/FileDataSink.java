package com.enotrust.file.sink;

import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSink;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSource;
import org.eclipse.edc.connector.dataplane.spi.pipeline.StreamResult;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public class FileDataSink implements DataSink {

    private final String destinationPath;
    private final Monitor monitor;

    public FileDataSink(String destinationPath, Monitor monitor) {
        this.destinationPath = destinationPath;
        this.monitor = monitor;
    }

    @Override
    public CompletableFuture<StreamResult<Object>> transfer(DataSource source) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var result = source.openPartStream();
                if (result.failed()) {
                    return StreamResult.error("Failed to open source: " + result.reason());
                }

                var parts = result.getContent().toList();
                var baseDir = Path.of(destinationPath).toAbsolutePath().normalize();
                Files.createDirectories(baseDir);

                for (var part : parts) {
                    var fileName = part.name();
                    if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
                        return StreamResult.error("Invalid file name in part: " + fileName);
                    }

                    var targetFile = baseDir.resolve(fileName).normalize();
                    if (!targetFile.startsWith(baseDir)) {
                        return StreamResult.error("Path traversal detected: " + fileName);
                    }

                    monitor.debug("FileDataSink: writing " + fileName + " to " + targetFile);

                    try (InputStream in = part.openStream()) {
                        Files.copy(in, targetFile);
                    } catch (IOException e) {
                        monitor.severe("Failed to write file: " + targetFile, e);
                        return StreamResult.error("Failed to write file: " + targetFile);
                    }
                }

                return StreamResult.success();
            } catch (Exception e) {
                monitor.severe("File transfer failed", e);
                return StreamResult.error("File transfer failed: " + e.getMessage());
            }
        });
    }
}
