ifeq ($(OS),Windows_NT)
GRADLEW := .\gradlew.bat
else
GRADLEW := ./gradlew
endif

GRADLE_FLAGS ?= --stacktrace

.PHONY: help run build test lint clean

help:
	@echo make run    - Start Suwayomi with the bundled WebUI
	@echo make build  - Build the server JAR in server/build
	@echo make test   - Run the Gradle tests
	@echo make lint   - Check Kotlin formatting
	@echo make clean  - Remove Gradle build outputs

run:
	$(GRADLEW) :server:downloadWebUI :server:run $(GRADLE_FLAGS)

build:
	$(GRADLEW) :server:downloadWebUI :server:shadowJar $(GRADLE_FLAGS)

test:
	$(GRADLEW) test $(GRADLE_FLAGS)

lint:
	$(GRADLEW) ktlintCheck $(GRADLE_FLAGS)

clean:
	$(GRADLEW) clean $(GRADLE_FLAGS)
