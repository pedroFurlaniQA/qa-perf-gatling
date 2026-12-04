# Runs any simulation in a container: same JDK and Maven everywhere (laptop, Jenkins, CI).
#   docker build -t qa-perf-gatling .
#   docker run --rm -v "${PWD}/target:/app/target" qa-perf-gatling
#   docker run --rm -e PROFILE=load -e RATE=5 qa-perf-gatling -Dgatling.simulationClass=perf.simulations.EcommerceSimulation
FROM eclipse-temurin:25-jdk

WORKDIR /app

# 1. Dependencies first: this layer is cached until pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

# 2. Then the tests: compiled at build time, so a broken simulation fails `docker build`.
COPY src/ src/
RUN ./mvnw -B -q test-compile

ENTRYPOINT ["./mvnw", "-B", "gatling:test"]
CMD []
