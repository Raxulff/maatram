# Maatram API (Spring Boot). Built and run by Render (see render.yaml).
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src/main ./src/main
RUN mvn -q -B -DskipTests package && cp target/*.jar app.jar

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd -r -u 10001 maatram
COPY --from=build /app/app.jar /tmp/app.jar
# Unpacked jar + quick compiler: the free server (a tenth of a CPU) starts about 30% faster.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
RUN java -Djarmode=tools -jar /tmp/app.jar extract --destination /app && rm /tmp/app.jar
COPY deploy/seed /app/seed
COPY docker-entrypoint.sh /app/docker-entrypoint.sh
RUN chmod +x /app/docker-entrypoint.sh
USER maatram
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
