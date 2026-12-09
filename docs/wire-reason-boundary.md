# Wire/Reason integration

This note documents the implemented boundary between GM reasons, Wire bean
creation, and RX startup handling.

## Reason transport

`Maybe.resolve()` provides concise access from methods whose signature cannot
return a `Maybe`. An unsatisfied value is transported as
`UnsatisfiedMaybeTunneling` (UMT). UMT is a short-range control-flow mechanism,
not an application error to expose at an arbitrary outer boundary.

`ReasonBoundary` makes that range explicit:

- `ReasonBoundary.get(Supplier<? extends T>)` returns `Maybe<T>`;
- `ReasonBoundary.run(Runnable)` returns the transported `Reason`, or `null` on
  success;
- `ReasonBoundary.isActive()` lets framework integrations detect a bounded
  reason-aware call.

Both operations establish their scope through `GmPlatform` context values, so
the JVM and GWT implementations can provide the appropriate dynamic-context
mechanism independently.

## Wire's neutral role

Wire does not depend on GM reasons. A `WireExceptionTransformer`, configured on
the `WireContextBuilder`, may translate failures leaving managed bean creation
methods. Wire also attaches a stackless `WireExceptionContext` containing the
observed `InstancePath`.

This keeps the core mechanism generic:

1. the original failure leaves a managed bean method;
2. Wire records the bean path without replacing its stack trace;
3. the configured host transformer decides whether the failure type may cross
   the Wire boundary.

The ASM and ClassFile enrichment backends implement the same behavior and are
covered by parity tests.

## RX integration

RX installs `RxWireExceptionHandling.transform` as Wire's exception transformer.

- A UMT inside an active `ReasonBoundary` remains visible to that boundary and
  is converted back to a `Reason` or `Maybe` there.
- An unbounded UMT is converted to `ReasonException`, preventing the transport
  mechanism from leaking into ordinary application code.
- During platform startup, RX extracts the reason from UMT or
  `ReasonException`. If Wire supplied a bean path, RX wraps the cause in an
  `InternalError` whose text identifies the failing Wire initialization path.
- Unrelated exceptions retain their normal exceptional behavior.

This yields a small and explicit contract: GM owns structural reason transport,
Wire contributes neutral bean-path context and a transformation hook, and RX
connects both at its framework boundary.

## Usage

Use a regular `Maybe` return type whenever the method contract permits it. Use
`resolve()` only when a nearby reason-aware boundary exists. Framework entry
points that intentionally accept this transport must call `ReasonBoundary.get`
or `ReasonBoundary.run`; an unbounded UMT is treated as exceptional by RX.

