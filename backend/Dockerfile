# ---- build ----
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
# maven.test.skip: tests are compiled and run in CI (they need Docker for a real MySQL), not while building the image
RUN mvn -q -B -Dmaven.test.skip=true package && cp target/*.jar /app.jar

# ---- run ----
FROM eclipse-temurin:17-jre
# curl: health check. tesseract-ocr: reads images and scanned PDF pages (OCR). fontconfig, fonts and freetype: Java's headless graphics, which
# PDF page rendering and image scaling need - without them the JVM throws NoClassDefFoundError/UnsatisfiedLinkError on the first such call.
RUN apt-get update && apt-get install -y --no-install-recommends curl tesseract-ocr tesseract-ocr-eng fontconfig fonts-dejavu-core libfreetype6 \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd --system app && useradd --system --gid app --home /app app && mkdir -p /app/data && chown -R app:app /app
WORKDIR /app
COPY --from=build /app.jar /app/app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom -Djava.awt.headless=true"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=10 CMD curl -fs http://127.0.0.1:8080/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
