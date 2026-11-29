import org.gradle.api.artifacts.dsl.LockMode

plugins {
	kotlin("jvm") version "2.3.21"
	kotlin("plugin.spring") version "2.3.21"
	kotlin("plugin.jpa") version "2.3.21"

	id("org.springframework.boot") version "4.1.1"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "com.abeesmall.tournup"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

tasks.bootJar {
    archiveFileName.set("tournup.jar")
}

repositories {
	mavenCentral()
}

listOf(
    "compileClasspath",
    "runtimeClasspath",
    "productionRuntimeClasspath",
    "testCompileClasspath",
    "testRuntimeClasspath",
).forEach { configurationName ->
    configurations.named(configurationName) {
        resolutionStrategy.activateDependencyLocking()
    }
}

dependencyLocking {
    lockMode = LockMode.STRICT
}

dependencies {
    implementation("com.aventrix.jnanoid:jnanoid:2.0.0")
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-data-rest")
	implementation("org.hibernate.orm:hibernate-envers")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("tools.jackson.module:jackson-module-kotlin")

	runtimeOnly("org.flywaydb:flyway-database-postgresql")
	runtimeOnly("org.postgresql:postgresql")

	developmentOnly("org.springframework.boot:spring-boot-devtools")

	testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
	testImplementation("org.springframework.boot:spring-boot-data-jpa-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.springframework.boot:spring-boot-starter-security-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:testcontainers-postgresql")

	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
	}
}

tasks.withType<Test> {
	useJUnitPlatform()
}

val tools = sourceSets.create("tools") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

configurations[tools.implementationConfigurationName]
    .extendsFrom(configurations.implementation.get())

configurations[tools.runtimeOnlyConfigurationName]
    .extendsFrom(configurations.runtimeOnly.get())

listOf(
    tools.compileClasspathConfigurationName,
    tools.runtimeClasspathConfigurationName,
).forEach { configurationName ->
    configurations.named(configurationName) {
        resolutionStrategy.activateDependencyLocking()
    }
}

tasks.register<JavaExec>("seedTournaments") {
    group = "development"
    description = "Seed local dummy tournaments"
    classpath = tools.runtimeClasspath
    mainClass.set("com.abeesmall.tournup.tools.tournament.SeedTournamentsKt")
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
}
