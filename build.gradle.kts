plugins {
    id("fabric-loom") version "1.14-SNAPSHOT"
}

val game = "1.21.11"

group = "dadou.pushui"
version = "0.1.0"
base.archivesName = "dadou-pushui"

repositories {
    maven {
        name = "meteor-maven"
        url = uri("https://maven.meteordev.org/releases")
    }
    maven {
        name = "meteor-maven-snapshots"
        url = uri("https://maven.meteordev.org/snapshots")
    }
}

// 在真的游戏里自动测试用的，不会打进成品 jar
fabricApi {
    configureTests {
        createSourceSet = true
        modId = "dadou-pushui-test"
        enableGameTests = false
        enableClientGameTests = true
        eula = true
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$game")
    mappings("net.fabricmc:yarn:$game+build.3:v2")
    modImplementation("net.fabricmc:fabric-loader:0.18.2")

    modImplementation("meteordevelopment:meteor-client:$game-SNAPSHOT")

    "modGametestImplementation"("net.fabricmc.fabric-api:fabric-api:0.141.4+$game")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks {
    processResources {
        val props = mapOf("version" to project.version, "minecraft_version" to game)
        inputs.properties(props)
        filteringCharset = "UTF-8"
        filesMatching("fabric.mod.json") { expand(props) }
    }

    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release = 21
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
    }
}
