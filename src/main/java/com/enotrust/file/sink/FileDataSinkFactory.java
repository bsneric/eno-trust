package com.enotrust.file.sink;

import com.enotrust.file.dataaddress.FileDataAddress;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSink;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSinkFactory;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.types.domain.transfer.DataFlowStartMessage;

import java.nio.file.Files;
import java.nio.file.Path;

public class FileDataSinkFactory implements DataSinkFactory {

    private final Monitor monitor;

    public FileDataSinkFactory(Monitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public String supportedType() {
        return FileDataAddress.TYPE;
    }

    @Override
    public DataSink createSink(DataFlowStartMessage request) {
        var dataAddress = request.getDestinationDataAddress();
        var destPath = dataAddress.getStringProperty(FileDataAddress.PATH);

        return new FileDataSink(destPath, monitor);
    }

    @Override
    public Result<Void> validateRequest(DataFlowStartMessage request) {
        var dataAddress = request.getDestinationDataAddress();
        var destPath = dataAddress.getStringProperty(FileDataAddress.PATH);

        if (destPath == null || destPath.isBlank()) {
            return Result.failure("File sink data address must contain a 'path' property");
        }

        var path = Path.of(destPath);
        if (Files.exists(path) && !Files.isDirectory(path)) {
            return Result.failure("Destination path is an existing file, not a directory: " + destPath);
        }

        return Result.success();
    }
}
