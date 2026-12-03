# RAO Stop Condition & Early Interruption

When running Remedial Action Optimizations (RAO) on complex power grids, computations can take significant time depending on the network size, number of contingencies, and search-tree depth. The **RAO Stop Condition** mechanism allows callers to dynamically monitor, control, and interrupt the optimization process.

This feature enables use cases such as:
- Enforcing hard computation deadlines or timeouts.
- Gracefully stopping the RAO when an operational deadline is reached while still retrieving the best intermediate results computed so far.
- Cancelling ongoing optimizations asynchronously (e.g., in response to user cancellation from an interactive UI or an API request).

---

## The `RaoStopCondition` Interface

The {src}`RaoStopCondition<ra-optimisation/rao-api/src/main/java/com/powsybl/openrao/raoapi/RaoStopCondition.java>` is a functional interface in the `open-rao-rao-api` module:

```java
@FunctionalInterface
public interface RaoStopCondition {

    RaoInterruptionKind getInterruptionKind();

    RaoStopCondition NO_OP = () -> RaoInterruptionKind.DO_NOT_STOP;
}
```

The method `getInterruptionKind()` is polled regularly by the RAO engine at various execution checkpoints.

```{warning}
**Implementations of `RaoStopCondition` must not throw exceptions.**  
If `getInterruptionKind()` throws an exception, the internal interruption handler catches it and wraps it into an `OpenRaoException`, which causes the entire RAO computation to fail abnormally rather than stopping gracefully.
```

---

## Interruption Kinds (`RaoInterruptionKind`)

The {src}`RaoInterruptionKind<ra-optimisation/rao-api/src/main/java/com/powsybl/openrao/raoapi/RaoInterruptionKind.java>` enum defines three distinct interruption behaviors:

```java
public enum RaoInterruptionKind {
    DO_NOT_STOP,
    AS_SOON_AS_RESULTS_AVAILABLE,
    AS_SOON_AS_POSSIBLE
}
```

1. **`DO_NOT_STOP`**  
   The optimization process continues normally without interruption until it reaches natural completion.

2. **`AS_SOON_AS_RESULTS_AVAILABLE`**  
   The optimization process stops as soon as usable intermediate results are ready.  
   - If the RAO has already produced valid intermediate results (for example, after completing the first preventive optimization or post-contingency optimizations), the algorithm stops immediately and returns those results.
   - If no intermediate results are available yet (e.g., during the initial sensitivity analysis or early preventive search tree), the RAO continues running until the first viable result state is reached, and only then interrupts.

3. **`AS_SOON_AS_POSSIBLE`**  
   The optimization process stops immediately at the next cancellation checkpoint, regardless of whether intermediate results are available. If interrupted before any results could be produced, an empty/default `RaoResult` is returned.

---

## Examples & Code Snippets

### 1. Default (No-Op) Execution

If no early interruption is required, pass `RaoStopCondition.NO_OP`:

```java
RaoResult result = new OpenRao().run(raoInput, raoParameters, reportNode, RaoStopCondition.NO_OP).join();
```

### 2. Time-Based Stop Condition (Deadline / Timeout)

You can define a deadline-based stop condition to stop the optimization after a given duration:

```java
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;

import java.time.Instant;

public class TargetEndInstantRaoStopCondition implements RaoStopCondition {
    private final Instant deadline;

    public TargetEndInstantRaoStopCondition(Instant deadline) {
        this.deadline = deadline;
    }

    @Override
    public RaoInterruptionKind getInterruptionKind() {
        if (Instant.now().isAfter(deadline)) {
            // Request graceful early stop with available results
            return RaoInterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE;
        }
        return RaoInterruptionKind.DO_NOT_STOP;
    }
}
```

Usage:

```java
Instant deadline = Instant.now().plusSeconds(30);
RaoStopCondition stopCondition = new TargetEndInstantRaoStopCondition(deadline);

RaoResult result = new OpenRao().run(raoInput, raoParameters, reportNode, stopCondition).join();
```

### 3. Asynchronous Cancellation with `AtomicRaoStopCondition`

OpenRAO provides a built-in thread-safe implementation: {src}`AtomicRaoStopCondition<ra-optimisation/rao-api/src/main/java/com/powsybl/openrao/raoapi/AtomicRaoStopCondition.java>`. It allows an external thread (e.g., a REST controller or UI action) to signal interruption:

```java
import com.powsybl.openrao.raoapi.AtomicRaoStopCondition;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoResult;

AtomicRaoStopCondition stopCondition = new AtomicRaoStopCondition();

// Start RAO asynchronously
CompletableFuture<RaoResult> futureResult = new OpenRao().run(raoInput, raoParameters, reportNode, stopCondition);

// Later, from another thread (e.g., upon user cancellation request):
stopCondition.sendStopSignal(RaoInterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE);

// Or to force immediate abortion:
// stopCondition.sendStopSignal(RaoInterruptionKind.AS_SOON_AS_POSSIBLE);

RaoResult result = futureResult.join();
```

---

## Under the Hood: `RaoInterrupter` and `RaoInterruptedException`

### Role of `RaoInterrupter`

Under the hood, OpenRAO optimization algorithms (such as [CASTOR](castor.md), FastRAO, and [MARMOT](marmot.md)) do not call `RaoStopCondition` directly at every line. Instead, they use the internal utility class `RaoInterrupter`:

```java
public class RaoInterrupter {

    private final Supplier<Boolean> mustStopSupplier;

    public RaoInterrupter(Supplier<Boolean> mustStopSupplier) {
        this.mustStopSupplier = mustStopSupplier;
    }

    public void throwIfMustInterrupt(ReportNode reportNode) {
        boolean mustStop;
        try {
            mustStop = mustStopSupplier.get();
        } catch (Exception e) {
            OpenRaoReports.reportErrorCheckingStopCondition(reportNode, e);
            throw new OpenRaoException("An error occurred while checking the RAO stop condition. Error was: " + e.getMessage(), e);
        }
        if (mustStop) {
            OpenRaoReports.reportRaoInterruption(reportNode);
            throw new RaoInterruptedException();
        }
    }
}
```

The algorithm passes `RaoInterrupter` down to computationally intensive subroutines, such as:
- Initial and post-perimeter sensitivity calculations
- Search-tree node evaluations and candidate comparisons
- Linear problem generation and solver iterations
- Contingency scenario optimizations

At each of these checkpoints, `raoInterrupter.throwIfMustInterrupt(reportNode)` is invoked.

### Two-Phase Interruption Strategy

Algorithms dynamically adapt the `mustStopSupplier` based on whether usable intermediate results are ready:

1. **Before results are available (Initial Phase):**  
   The interrupter only stops if immediate interruption was requested:
   ```java
   raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
   ```
   If `AS_SOON_AS_RESULTS_AVAILABLE` is requested, `mustStopSupplier` evaluates to `false`, allowing the engine to complete the ongoing phase until intermediate results are generated.

2. **After intermediate results are produced (Post-Results Phase):**  
   Once intermediate results (such as preventive or post-contingency results) are computed, the algorithm updates the interrupter:
   ```java
   raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() != RaoInterruptionKind.DO_NOT_STOP);
   ```
   Now, both `AS_SOON_AS_RESULTS_AVAILABLE` and `AS_SOON_AS_POSSIBLE` trigger an interruption.

### How `RaoInterruptedException` is Handled

When `throwIfMustInterrupt()` detects that the computation should stop, it throws a runtime exception: {src}`RaoInterruptedException<ra-optimisation/rao-api/src/main/java/com/powsybl/openrao/raoapi/RaoInterruptedException.java>`.

```{mermaid}
sequenceDiagram
    participant Caller
    participant OpenRao
    participant Algorithm as Optimization Algorithm (CASTOR/FastRAO/MARMOT)
    participant RaoInterrupter
    participant RaoStopCondition

    Caller->>OpenRao: run(raoInput, params, node, stopCondition)
    OpenRao->>Algorithm: run()
    loop Optimization Checkpoints
        Algorithm->>RaoInterrupter: throwIfMustInterrupt(reportNode)
        RaoInterrupter->>RaoStopCondition: getInterruptionKind()
        alt Must interrupt
            RaoInterrupter-->>Algorithm: throws RaoInterruptedException
        end
    end
    alt Interrupted during execution
        Algorithm-->>OpenRao: throws RaoInterruptedException(intermediateRaoResult)
        OpenRao-->>Caller: CompletableFuture<RaoResult> (completed with intermediate/default result)
    end
```

The exception flow ensures graceful termination:

1. **Intermediate Capture:** When caught inside algorithms (e.g., during the second preventive optimization), the engine attaches the latest computed `RaoResult` and appends execution metadata explaining which step was interrupted (via `RaoUtil.handleRaoInterruptedException(intermediateRaoResult, earlyStoppingStep)`), then re-throws `RaoInterruptedException(intermediateRaoResult)`.
2. **Top-Level Handling:** At the entry point (`OpenRao.run`), the `RaoInterruptedException` is caught, and the method returns a completed `CompletableFuture` containing either the intermediate `RaoResult` or a default empty result if no results were available:
   ```java
   try {
       return engine.call();
   } catch (RaoInterruptedException interruptedException) {
       return CompletableFuture.completedFuture(
           interruptedException.getRaoResult().orElse(defaultRaoResultSupplier.get())
       );
   }
   ```
3. **Execution Metadata and Termination Reason:** When a result is returned after early stopping, its [Metadata](../output-data/rao-result.md#metadata) extension contains details about the interruption step (for example: `"RAO was interrupted after contingency scenarios optimization."`), and its termination reason is indicated by `getTerminationReason()`:
   - `TerminationReason.INTERRUPTED_WITH_RESULTS` if usable intermediate results were obtained prior to stopping;
   - `TerminationReason.INTERRUPTED_WITHOUT_RESULTS` if the optimization was stopped before any results could be produced.
   - `TerminationReason.FINISHED` in normal uninterrupted runs.
