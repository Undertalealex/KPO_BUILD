# syntax=docker/dockerfile:1
# One Dockerfile for both services: docker build --build-arg SERVICE=file-storing-service .

FROM eclipse-temurin:25-jdk AS build
ARG SERVICE
WORKDIR /workspace
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY buildSrc/build.gradle.kts buildSrc/settings.gradle.kts buildSrc/
COPY buildSrc/src buildSrc/src
COPY file-storing-service/build.gradle.kts file-storing-service/
COPY file-storing-service/src file-storing-service/src
COPY file-analysis-service/build.gradle.kts file-analysis-service/
COPY file-analysis-service/src file-analysis-service/src
RUN --mount=type=cache,target=/root/.gradle \
    sed -i 's/\r$//' gradlew && chmod +x gradlew && \
    ./gradlew --no-daemon --console=plain ":${SERVICE}:installDist" -x test

FROM eclipse-temurin:25-jre
ARG SERVICE
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/${SERVICE}/build/install/${SERVICE}/ /app/
RUN ln -s /app/bin/${SERVICE} /app/bin/service
VOLUME /data
ENTRYPOINT ["/app/bin/service"]
