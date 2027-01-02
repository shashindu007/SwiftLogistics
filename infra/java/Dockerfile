# One file for all three programs. MODULE says which one.
# Build the jar files first: ./mvnw package -DskipTests
FROM eclipse-temurin:25-jre-alpine

# The program has no root rights. So a mistake in it cannot change the system of the container.
RUN adduser -D -H app
USER app
WORKDIR /app

ARG MODULE
COPY ${MODULE}/target/${MODULE}-*.jar app.jar

# Java takes half of the memory limit for its objects. The rest is for the code, the threads and the network.
# Without enough memory, the program ends, and Docker starts it again.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
