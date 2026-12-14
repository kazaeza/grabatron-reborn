# Asset-free development checks

Run from the repository root:

```sh
python3 qa/headless/run.py
```

Requirements: Python 3 and a Java runtime containing the JDK compiler module
(or a standard JDK with `javac`). No APK, Android device, original code or asset
archive is needed. The runner first syntax-checks every production Java file,
then compiles selected real production engines against small test-only facades,
and runs the main class of each `qa/headless/*.java` test (except the syntax
checker), plus the standalone radio relay and claw-economy tests from `tests/`. The claw economy check compiles the exact self-contained price/refill methods and constants extracted from ShipBridge.java at test time, not the complete ShipBridge class. Classes and temporary adapters are removed automatically.

The game APIs in the test facades are not replacements for the proprietary
runtime, and renderer/audio/physics behavior is not simulated. A passing test
checks the actual compiled mod engine's rules under controlled inputs, not
real-device integration. Keep the existing APK-based tests for that purpose.

For a new Java test, create a class whose name matches its filename, declare
its package, and provide `public static void main(String[] args)` with assertions
that throw on failure. Use `Host.instance = new Host()` with an isolated temporary
`Host.instance.root` directory for persistence tests. The active slot is 0-based.
`ShipBridge.tier`, `liftTier`, and `power`, plus the simulated campaign bridge's
mission/radar/plant state, are configurable.
