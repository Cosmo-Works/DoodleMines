# Doodle Mines

[DoodleMines.java](src/main/java/dev/cosmoworks/deepcore/DoodleMines.java) starts a Minestom mining game and a web dashboard backed by PostgreSQL.

Open this folder as a Gradle project in IntelliJ IDEA. Use JDK 25 for the project SDK, Gradle JVM and `JAVA_HOME`.
Start Docker Desktop and run these commands in PowerShell 7 from the project root. Reuse the same password for an existing database.

```powershell
$env:DB_PASSWORD = Read-Host "Local database password" -MaskInput
$env:DB_SSLMODE = "disable"
docker compose up -d --wait db
.\gradlew.bat run
```

Join `127.0.0.1:25565` in Minecraft Java 26.4.1 and open the [dashboard](http://127.0.0.1:8080).
If the port is busy, set `$env:MC_PORT = "25566"` before running Gradle and join on that port.
Keep this setup local. Offline mode lets anyone use another player's name.

For a private EC2 installation, [provision database secrets before publishing a release](deploy/README.md).
