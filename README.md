# Hex AI

`GameAI` and `BeeGameAI` are the legacy bots. `TreeGameAI` is a separate
Monte Carlo tree search bot. It ranks placements by connection distance once
per turn. During simulations it answers attacks on two-stone bridges and
collects evidence about moves played later in the simulation (RAVE).
The pie-rule swap is a separate move at the root. Its pure
`choose` method accepts a board snapshot and seed, so decisions can be tested
without Android.

All three bots take immediate wins, block immediate losses, and look for moves that give them two winning replies. With eight or fewer empty cells, they search for the fastest forced win against the best defense. Outside that search, each bot uses its own strategy.

On Windows, set `JAVA_HOME` to a JDK and run `./build.ps1`. The script runs
deterministic tactics and 20 games against random play, then creates
`build/hex-ai.jar`. To use it in Android, copy that JAR to
`../Hex/app/libs/hex-ai.jar`. The script packages only `com/hex/ai`; it must
not bundle `hex-core` classes.

Android exposes Tree as an experimental fourth difficulty alongside Bee. Medium
and Hard use Bee's beam search with alpha-beta bounds and stable move ordering.

## Comparing search revisions

The comparison runs both engines on the same JVM, swaps their seats for each
opening, and lets the second player take the pie-rule swap. It also reports
median move time on a three-stone position after warming both engines.
After running the build, compare with a saved JAR from the other revision
using PowerShell:

```powershell
java -cp "build/test-classes;build/main-classes;libs/hex-core.jar;../Hex/app/libs/gson-2.2.4.jar" com.hex.ai.TreeComparison previous.jar 11 3500 24 750099
```

The arguments are the baseline JAR, board size, simulation count, number of
opening pairs, and random seed. A final optional argument sets a different
simulation count for the baseline. Zero opening pairs runs only the timing test.

Against the Tree revision at `0c715d1`, the revised Java bot won 47 of 48 games
on 11×11 at 3,500 simulations per player per move (seed 750099), and 93 of 100
on 7×7 at 350 simulations (seed 2149). In a separate 7×7 browser match, Hard
Bee beat the revised Tree 54 games to 10 at Tree's default 3,500 simulations.
