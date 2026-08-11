FROM maven:3.9.11-eclipse-temurin-21 AS build

WORKDIR /workspace
ENV MAVEN_OPTS="-Xmx1024m"

COPY pom.xml ./
RUN mvn -B -q -DskipTests dependency:go-offline

COPY src/main ./src/main
RUN mvn -B -q -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-noble

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system apistation \
    && useradd --system --gid apistation --home-dir /app --shell /usr/sbin/nologin apistation

WORKDIR /app
COPY --from=build --chown=apistation:apistation /workspace/target/ApiStation.jar /app/ApiStation.jar

USER apistation
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/ApiStation.jar"]
