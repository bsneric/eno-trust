package com.enotrust.database.h2;

import com.enotrust.database.DatabaseDialectExtension;
import com.enotrust.database.Dialect;
import com.enotrust.database.h2.asset.H2AssetStatements;
import com.enotrust.database.h2.contractdefinition.H2ContractDefinitionStatements;
import com.enotrust.database.h2.contractnegotiation.H2ContractNegotiationStatements;
import com.enotrust.database.h2.dpi.H2DataPlaneInstanceStatements;
import com.enotrust.database.h2.edr.H2EdrIndexStatements;
import com.enotrust.database.h2.fcc.H2FederatedCatalogCacheStatements;
import com.enotrust.database.h2.jti.H2JtiValidationStatements;
import com.enotrust.database.h2.policy.H2PolicyMonitorStatements;
import com.enotrust.database.h2.policy.H2PolicyStatements;
import com.enotrust.database.h2.targetnode.H2TargetNodeStatements;
import com.enotrust.database.h2.transferprocess.H2TransferProcessStatements;
import org.eclipse.edc.catalog.cache.sql.FederatedCatalogCacheStatements;
import org.eclipse.edc.catalog.directory.sql.TargetNodeStatements;
import org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.AssetStatements;
import org.eclipse.edc.connector.controlplane.store.sql.contractdefinition.schema.ContractDefinitionStatements;
import org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.ContractNegotiationStatements;
import org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.SqlPolicyStoreStatements;
import org.eclipse.edc.connector.controlplane.store.sql.transferprocess.store.schema.TransferProcessStoreStatements;
import org.eclipse.edc.connector.dataplane.selector.store.sql.schema.DataPlaneInstanceStatements;
import org.eclipse.edc.connector.policy.monitor.store.sql.schema.PolicyMonitorStatements;
import org.eclipse.edc.edr.store.index.sql.schema.EndpointDataReferenceEntryStatements;
import org.eclipse.edc.jtivalidation.store.sql.schema.JtiValidationStoreStatements;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provides;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.sql.lease.spi.LeaseStatements;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.Clock;
import java.util.stream.Collectors;

/**
 * EDC 扩展入口，将所有 H2 方言实现注册到服务容器，并在启动时自动建表。
 */
@Provides({
        AssetStatements.class,
        SqlPolicyStoreStatements.class,
        ContractDefinitionStatements.class,
        ContractNegotiationStatements.class,
        TransferProcessStoreStatements.class,
        DataPlaneInstanceStatements.class,
        EndpointDataReferenceEntryStatements.class,
        FederatedCatalogCacheStatements.class,
        JtiValidationStoreStatements.class,
        PolicyMonitorStatements.class,
        TargetNodeStatements.class
})
public class H2DialectExtension extends DatabaseDialectExtension {

    public H2DialectExtension() {
        super(Dialect.H2);
    }

    @Inject
    private Clock clock;

    @Inject
    private DataSourceRegistry dataSourceRegistry;

    @Override
    protected void registerStatements(ServiceExtensionContext context) {
        context.getMonitor().info("H2DialectExtension: Registering H2 dialect implementations for all SQL stores.");

        var leaseStatements = new H2LeaseStatements();

        // 注册全局租约方言，覆盖默认的 BaseSqlLeaseStatements（PostgreSQL ON CONFLICT 语法，H2 不支持）
        context.registerService(LeaseStatements.class, leaseStatements);

        context.registerService(AssetStatements.class, new H2AssetStatements());
        context.registerService(SqlPolicyStoreStatements.class, new H2PolicyStatements());
        context.registerService(ContractDefinitionStatements.class, new H2ContractDefinitionStatements());
        context.registerService(ContractNegotiationStatements.class, new H2ContractNegotiationStatements(leaseStatements, clock));
        context.registerService(TransferProcessStoreStatements.class, new H2TransferProcessStatements(leaseStatements, clock));

        context.registerService(DataPlaneInstanceStatements.class, new H2DataPlaneInstanceStatements(leaseStatements, clock));
        context.registerService(EndpointDataReferenceEntryStatements.class, new H2EdrIndexStatements());
        context.registerService(FederatedCatalogCacheStatements.class, new H2FederatedCatalogCacheStatements());
        context.registerService(JtiValidationStoreStatements.class, new H2JtiValidationStatements());
        context.registerService(PolicyMonitorStatements.class, new H2PolicyMonitorStatements(leaseStatements, clock));
        context.registerService(TargetNodeStatements.class, new H2TargetNodeStatements());
    }

    @Override
    public void start() {
        if (!isActive()) {
            return;
        }
        var ds = dataSourceRegistry.resolve(DataSourceRegistry.DEFAULT_DATASOURCE);
        if (ds == null) {
            return;
        }
        var sql = readInitSql();
        // 移除注释行，再按分号拆分
        var cleanSql = sql.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .collect(java.util.stream.Collectors.joining("\n"));
        var statements = cleanSql.split(";");
        try (var conn = ds.getConnection();
             var stmt = conn.createStatement()) {
            for (var s : statements) {
                var trimmed = s.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                stmt.execute(trimmed);
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize H2 schema", e);
        }
    }

    private String readInitSql() {
        try (var is = getClass().getClassLoader().getResourceAsStream("db/init-h2.sql")) {
            if (is == null) {
                throw new RuntimeException("db/init-h2.sql not found on classpath");
            }
            return new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))
                    .lines().collect(Collectors.joining("\n"));
        } catch (Exception e) {
            throw new RuntimeException("Failed to read init-h2.sql", e);
        }
    }
}
