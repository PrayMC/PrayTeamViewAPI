plugins {
    `java-library`
    `maven-publish`
}

group = "me.praymc"
version = "1.0.0"

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 17 // 모드가 지원하는 가장 낮은 서버(1.20.1)의 자바 버전
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.20.1-R0.1-SNAPSHOT")
    testImplementation("io.papermc.paper:paper-api:1.20.1-R0.1-SNAPSHOT")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    val projectVersion = version.toString()
    inputs.property("version", projectVersion)
    filesMatching("plugin.yml") { expand("version" to projectVersion) }
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("maven") { from(components["java"]) }
    }
}
