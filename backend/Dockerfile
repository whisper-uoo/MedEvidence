FROM maven:3.9-eclipse-temurin-17
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -q -DskipTests package
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/target/medevidence-1.0.0.jar"]
