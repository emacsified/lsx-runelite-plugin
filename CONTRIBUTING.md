# Contributing to the LSX RuneLite plugin

## Building and running

Requires Java 11.

```bash
./gradlew build          # compile and run tests
./gradlew run            # launch RuneLite (developer mode) with the plugin loaded
./gradlew run -PlsxApi=http://127.0.0.1:8077   # point the dev client at a local LSX server
```

The `-PlsxApi` override sets the JVM property `lsx.apiUrl`. It's for development only and is
never shown in the plugin settings.

**Jagex accounts in the dev client:** follow RuneLite's
[Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) guide.

### How trade logging works

- **What RuneLite reports:** a `GrandExchangeOfferChanged` event with the slot's running totals (quantity filled so far and gp spent so far). It replays every slot when you log in or hop worlds.
- **Batching:** the plugin batches changes once per game tick, and ignores the bogus "empty slot" events the client fires while logging in or hopping.
- **Fill tracking on lsx.ge:** the server keeps the last snapshot of each slot and records only the newly filled quantity, at the average price of those fills. Replays never double-count.

## Releasing an update

1. Bump `version` in both `build.gradle` and `runelite-plugin.properties`, and run `./gradlew build`.
2. Commit and push to `main`.
3. In the Plugin Hub fork, set `commit=` in `plugins/lumbridge-stock-exchange` to the new full hash and open a pull
   request to [runelite/plugin-hub](https://github.com/runelite/plugin-hub). Leave the `warning=` line as it is:
   changing it holds up review, and players only see it on first install.

The server only ever adds fields to the plugin API, so older plugin versions keep working after a site update.
