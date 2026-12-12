# McT-Challenge - Paper Plugin

Ein Minecraft Paper Plugin entwickelt mit **Java 25** für **Paper 26.3**.

## Projekt-Struktur

```
mc-t-challenge/
├── app/                          # Plugin-Quellcode
│   ├── build.gradle              # Java 25 + Paper API 26.3
│   └── src/main/
│       ├── java/io/github/joonas/mcchallenge/
│       │   └── McTChallengePlugin.java
│       └── resources/
│           └── plugin.yml
├── server/                       # Lokaler Test-Server
│   ├── paper.jar                 # Paper 26.3 Build #273
│   ├── eula.txt                  # EULA akzeptiert
│   ├── server.properties         # Server-Konfiguration
│   ├── start.sh                  # Start-Skript
│   └── plugins/                  # Plugin wird hierhin kopiert
├── build.gradle                  # Root build mit Server-Tasks
├── settings.gradle
└── gradlew                       # Gradle Wrapper (9.3.0)
```

## Befehle

### Plugin bauen
```bash
./gradlew build
```
Erstellt das Plugin-JAR in `app/build/libs/mc-t-challenge-1.0.0.jar`

### Plugin auf Test-Server deployen
```bash
./gradlew deployPlugin
```
Baut das Plugin und kopiert es nach `server/plugins/`

### Test-Server starten (mit Plugin)
```bash
./gradlew runServer
```
Baut das Plugin, kopiert es und startet den Paper-Server auf Port **25565**

### Server manuell starten
```bash
cd server && ./start.sh
```

### Paper neu herunterladen
```bash
./gradlew downloadPaper
```

## Server-Zugang

| Einstellung | Wert |
|-------------|------|
| Adresse | `localhost:25565` |
| Online-Modus | aus (für lokalen Test) |
| Gamemode | Creative |
| Schwierigkeit | Easy |

## Entwicklung

- **Java**: 25 (LTS)
- **Paper API**: 26.3 (neueste stable)
- **Gradle**: 9.3.0
- **Build-Tool**: Shadow Plugin 9.6.1 (Fat-JAR)
