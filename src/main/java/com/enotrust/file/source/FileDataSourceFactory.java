package com.enotrust.file.source;

import com.enotrust.file.dataaddress.FileDataAddress;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSource;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSourceFactory;
import org.eclipse.edc.connector.dataplane.spi.pipeline.InputStreamDataSource;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.domain.transfer.DataFlowStartMessage;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.nio.file.Path;

public class FileDataSourceFactory implements DataSourceFactory {

    private static final String SOURCE_DIR_PROPERTY = "enotrust.file.source.dir";

    private final Monitor monitor;
    private final Path allowedBase;

    public FileDataSourceFactory(ServiceExtensionContext context) {
        this.monitor = context.getMonitor();
        var baseDir = context.getSetting(SOURCE_DIR_PROPERTY, "/data/files");
        this.allowedBase = Path.of(baseDir).toAbsolutePath().normalize();
    }

    public FileDataSourceFactory(Monitor monitor, Path allowedBase) {
        this.monitor = monitor;
        this.allowedBase = allowedBase;
    }

    @Override
    public String supportedType() {
        return FileDataAddress.TYPE;
    }

    @Override
    public DataSource createSource(DataFlowStartMessage request) {
        var dataAddress = request.getSourceDataAddress();
        var filePath = dataAddress.getStringProperty(FileDataAddress.PATH);

        monitor.debug("FileDataSource: reading from " + filePath);

        try {
            var resolved = allowedBase.resolve(filePath).normalize();
            var realPath = resolved.toRealPath();

            if (!realPath.startsWith(allowedBase.toRealPath())) {
                throw new SecurityException("Path traversal: " + filePath + " resolves outside " + allowedBase);
            }

            var file = realPath.toFile();
            var inputStream = new FileInputStream(file);
            return new InputStreamDataSource(file.getName(), inputStream);
        } catch (FileNotFoundException e) {
            throw new RuntimeException("File not found: " + filePath, e);
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to read file: " + filePath, e);
        }
    }

    @Override
    public Result<Void> validateRequest(DataFlowStartMessage request) {
        var dataAddress = request.getSourceDataAddress();
        var filePath = dataAddress.getStringProperty(FileDataAddress.PATH);

        if (filePath == null || filePath.isBlank()) {
            return Result.failure("File source must contain a 'path' property");
        }

        try {
            var resolved = allowedBase.resolve(filePath).normalize().toRealPath();
            if (!resolved.startsWith(allowedBase.toRealPath())) {
                return Result.failure("Path traversal detected: " + filePath);
            }
            if (!resolved.toFile().isFile()) {
                return Result.failure("Not a file or not found: " + resolved);
            }
            if (!resolved.toFile().canRead()) {
                return Result.failure("File not readable: " + resolved);
            }
            return Result.success();
        } catch (Exception e) {
            return Result.failure("Invalid path: " + filePath + " (" + e.getMessage() + ")");
        }
    }
}
