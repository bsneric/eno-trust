plugins {
    `java-library`
    id("application")
    id("com.gradleup.shadow") version "9.6.0"
}

group = "com.enotrust"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

dependencies {
    // EDC 控制平面：一次性引入所有运行时组件
    runtimeOnly("org.eclipse.edc:controlplane-base-bom:0.18.0")

    // Mock IAM（开发阶段使用）
    runtimeOnly("org.eclipse.edc:iam-mock:0.18.0")

    // 单参与者 context 配置（iam-mock 生成令牌时需读取当前参与者的 context 配置，如 edc.mock.region）
    // controlplane-base-bom 声明了它但不传递，需显式引入，否则装配空 InMemory 导致协商第一步失败
    runtimeOnly("org.eclipse.edc:participant-context-connector-classic-core:0.18.0")

    // EDC SPI：编写自定义扩展所需的接口
    implementation("org.eclipse.edc:asset-spi:0.18.0")
    implementation("org.eclipse.edc:web-spi:0.18.0")

    // Policy SPI：编写自定义策略扩展所需的接口
    implementation("org.eclipse.edc:contract-spi:0.18.0")
    implementation("org.eclipse.edc:policy-engine-spi:0.18.0")
    implementation("org.eclipse.edc:policy-model:0.18.0")
    implementation("org.eclipse.edc:json-ld-spi:0.18.0")

    // JAX-RS API：@Path、@GET 等 REST 注解
    implementation("jakarta.ws.rs:jakarta.ws.rs-api:4.0.0")

    // 国密算法（SM2/SM3/SM4）：BouncyCastle，EDC 运行时已传递引入，此处显式声明供编译期使用
    implementation("org.bouncycastle:bcprov-jdk18on:1.84")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.84")

    // SQL 持久化 BOM：引入所有控制平面 SQL 存储
    runtimeOnly("org.eclipse.edc:controlplane-feature-sql-bom:0.18.0")

    // 连接池服务（H2 不需要连接池，但保留以兼容 EDC 框架初始化）
    runtimeOnly("org.eclipse.edc:sql-pool-apache-commons:0.18.0")

    // ── SQL Store 编译期依赖（供 H2 方言类继承）──
    implementation("org.eclipse.edc:util-lib:0.18.0")
    implementation("org.eclipse.edc:sql-lib:0.18.0")
    implementation("org.eclipse.edc:sql-lease:0.18.0")
    implementation("org.eclipse.edc:sql-lease-spi:0.18.0")
    implementation("org.eclipse.edc:asset-index-sql:0.18.0")
    implementation("org.eclipse.edc:policy-definition-store-sql:0.18.0")
    implementation("org.eclipse.edc:contract-definition-store-sql:0.18.0")
    implementation("org.eclipse.edc:contract-negotiation-store-sql:0.18.0")
    implementation("org.eclipse.edc:transfer-process-store-sql:0.18.0")
    implementation("org.eclipse.edc:data-plane-instance-store-sql:0.18.0")
    implementation("org.eclipse.edc:edr-index-sql:0.18.0")
    implementation("org.eclipse.edc:federated-catalog-cache-sql:0.18.0")
    implementation("org.eclipse.edc:jti-validation-store-sql:0.18.0")
    implementation("org.eclipse.edc:policy-monitor-store-sql:0.18.0")
    implementation("org.eclipse.edc:target-node-directory-sql:0.18.0")
    implementation("org.eclipse.edc:transaction-datasource-spi:0.18.0")

    // H2 嵌入式数据库驱动（保留作备用）
    runtimeOnly("com.h2database:h2:2.3.232")

    // PostgreSQL JDBC 驱动
    runtimeOnly("org.postgresql:postgresql:42.7.4")

    // openGauss JDBC 驱动（国产化数据库，PG 同源；版本以 Maven Central 最新稳定版为准）
    runtimeOnly("org.opengauss:opengauss-jdbc:6.0.3-og")

    // KingbaseES JDBC 驱动（人大金仓，PG 兼容模式）
    runtimeOnly("cn.com.kingbase:kingbase8:9.0.1")

    // FISCO BCOS Java SDK（区块链可信存证，国密模式）
    implementation("org.fisco-bcos.java-sdk:fisco-bcos-java-sdk:3.8.0")

    // 日志实现
    runtimeOnly("ch.qos.logback:logback-classic:1.5.12")

    // ── OAuth2 支持 ──
    implementation("org.eclipse.edc:oauth2-spi:0.18.0")
    implementation("org.eclipse.edc:oauth2-client:0.18.0")
    implementation("org.eclipse.edc:data-plane-http-oauth2-core:0.18.0")

    // ── 数据平面（文件传输等）──
    implementation("org.eclipse.edc:data-plane-core:0.18.0")
    implementation("org.eclipse.edc:data-plane-util:0.18.0")
    implementation("org.eclipse.edc:data-plane-http:0.18.0")
    implementation("org.eclipse.edc:data-plane-iam:0.18.0")
    implementation("org.eclipse.edc:data-plane-signaling-api:0.18.0")
    implementation("org.eclipse.edc:data-plane-signaling-client:0.18.0")
    implementation("org.eclipse.edc:data-plane-signaling:0.18.0")
    implementation("org.eclipse.edc:data-plane-signaling-core:0.18.0")
    runtimeOnly("org.eclipse.edc:http-lib:0.18.0")
    runtimeOnly("org.eclipse.edc:dsp-http-core:0.18.0")
    runtimeOnly("org.eclipse.edc:control-api-configuration:0.18.0")
    implementation("org.eclipse.edc:data-plane-self-registration:0.18.0")
    implementation("org.eclipse.edc:edr-cache-api:0.18.0")
    implementation("org.eclipse.edc:edr-store-core:0.18.0")
    implementation("org.eclipse.edc:edr-store-receiver:0.18.0")

    // 测试
    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.bouncycastle:bcprov-jdk18on:1.84")
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.84")
}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}

tasks.register<JavaExec>("runProvider") {
    group = "application"
    description = "启动 EDC 连接器（Provider 配置）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
    jvmArgs = listOf("-Dedc.fs.config=${project.findProperty("edc.config") ?: "${projectDir}/provider-configuration.properties"}")
}

tasks.register<JavaExec>("runConsumer") {
    group = "application"
    description = "启动 EDC 连接器（Consumer 配置）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
    jvmArgs = listOf("-Dedc.fs.config=${project.findProperty("edc.config") ?: "${projectDir}/consumer-configuration.properties"}")
}

tasks.register<JavaExec>("deployEvidenceContract") {
    group = "application"
    description = "部署 FISCO 国密链存证合约（EvidenceStore），输出合约地址"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.enotrust.blockchain.fisco.EvidenceContractDeployer")
    args = listOf((project.findProperty("fisco.config") ?: "provider-configuration-fisco.properties").toString())
}

tasks.shadowJar {
    mergeServiceFiles()
    archiveFileName.set("enotrust-connector.jar")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

tasks.test {
    useJUnitPlatform()
}
