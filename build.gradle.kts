plugins {
    application
}

group = "dev.cosmoworks"
version = "0.1.0"

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

dependencies {
    implementation("net.minestom:minestom:2026.12.17a-26.4.1")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("com.google.code.gson:gson:2.15.0")
    runtimeOnly("org.postgresql:postgresql:42.7.15")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.20")

    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "dev.cosmoworks.deepcore.DoodleMines"
}

tasks.test {
    useJUnitPlatform()
    outputs.upToDateWhen { System.getenv("TEST_DB_PORT") == null }
}
