FROM eclipse-temurin:25-jre
WORKDIR /app
COPY build/install/deepcore/lib/ lib/
USER 10001
ENTRYPOINT ["java", "-cp", "lib/*", "dev.cosmoworks.deepcore.DoodleMines"]
