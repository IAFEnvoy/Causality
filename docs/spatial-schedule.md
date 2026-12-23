# Spatial scheduling and time skips

Run `./gradlew.bat spatialScheduleTest` from the project directory.
This runs without launching Minecraft.

Set simulation `offline_ticks` to a positive integer (for example 24000).
The default 0 preserves player-driven continent activity. With a positive value,
discovered continents receive causality:continent_active at period boundary + 1,
through the normal timer queue and continent tier budget. Player sampling still
discovers geography, but does not also emit continent activity. No players or an
explicit skip disables spatial sampling; existing frozen work commits first.
World, calendar and timer boundaries remain active during skips.

Known continent origins are stored inside data/causality/ledger.dat. Bootstrap imports
existing sect-site origins. Old discovered continents without a sect site need
one new player visit. Abstract scheduling does not query the atlas, load chunks,
survey new sect sites, or synthesize actor/player events.

The independent test covers sampling gates and 10000 comparisons of single-tick
periods against jumps and arbitrary interrupted/resumed boundaries, including
disabled, negative and near-overflow cases. It does not exercise a running server,
SavedData I/O, or timer transactions. A live integration check should discover a
continent, log out, advance past two offline periods, save/reload, and compare
continent event timestamps/order to the same seed with single-tick advancement;
repeat with a low continent budget and a frozen pending frame.
