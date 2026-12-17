# Ingredient Encyclopedia Search

A small client-side NeoForge addon for LOTMCraft (Minecraft 1.21.1) that adds a search box to the Ingredient Encyclopedia.
Search by name, pathway, sequence or where an ingredient is found, then click a result to jump to its page.
Open the box with `Ctrl+F` or `/` while the encyclopedia is open.

Client Sided Mod! (Servers don't need it).

## Building

```
./gradlew build
```

The jar ends up in `build/libs/`.

The addon reads LOTMCraft only through reflection, so it does not compile against it.
To test with `./gradlew runClient`, put a LOTMCraft jar at `libs/lotmcraft-1.14-main.jar` (it is not included in this repo).
