package com.enotrust.file;

import com.enotrust.file.sink.FileDataSinkFactory;
import com.enotrust.file.source.FileDataSourceFactory;
import org.eclipse.edc.connector.dataplane.spi.pipeline.PipelineService;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

@Extension(value = "File Transfer")
public class FileTransferExtension implements ServiceExtension {

    @Inject
    private PipelineService pipelineService;

    private Monitor monitor;

    @Override
    public void initialize(ServiceExtensionContext context) {
        this.monitor = context.getMonitor();

        pipelineService.registerFactory(new FileDataSourceFactory(context));
        pipelineService.registerFactory(new FileDataSinkFactory(monitor));

        monitor.info("FileTransferExtension 已启动，已注册 File 数据源和数据目标工厂");
    }
}
