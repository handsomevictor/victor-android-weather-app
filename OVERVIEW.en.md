# Weather

[中文](OVERVIEW.md)

An open-source weather app for Android, without ads.

No login · no server · data stays on the phone · free

```mermaid
flowchart LR
    A["Open-Meteo<br/>weather"] --> P
    B["Météo-France, KDE<br/>alerts"] --> P
    C["ECMWF<br/>temperature and rain<br/>of the world"] --> P
    P[("Saved on<br/>the phone")] --> O["Pages<br/>Widgets<br/>Notifications"]
```

| Feature | Source | When the source is down |
|---|---|---|
| Weather and widgets | Open-Meteo | Shows what was saved last |
| Alerts | Météo-France in France, KDE elsewhere | France has a spare source |
| Trip climate | Past weather from Open-Meteo | What was downloaded stays |
| Globe | ECMWF | The copy at Google, then spare pictures on GitHub |
| Updates of the app | GitHub | Looks again later |

Made with Kotlin and Jetpack Compose.

## What is special

- **No server in between**: the phone asks the weather services itself, and does not need Google services.
- **Official alerts**: each one is notified once, and again only when it gets worse.
- **Trip climate**: answers "what is Iceland like in March?", and compares two or three places.
- **Globe**: turn it and zoom in to see temperature and precipitation from the past 6 days to more than 5 days ahead. One tap downloads everything, so dragging never waits.
- **Opens without a connection**: pages and widgets first read what the phone has saved.

## What was hard

| Problem | Solution |
|---|---|
| Without a server, nobody can push an alert to the phone | The phone looks by itself: every 30 minutes, and every 15 during an orange or red alert. So an alert can be a little late |
| The data of the world is large, and the globe must turn smoothly | Coarse pictures first. A fine one is downloaded only after zooming in. The graphics chip draws them |
| Alerts must be quick and the battery must last | Only small requests in the background, when Android allows them. Animations run only while the app is open |
| Without Google services, a phone may not know the names of places | The app has its own list of towns |

More, in Chinese: [`docs/`](docs/)
