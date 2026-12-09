# Application release reflection

## Purpose

An assembled Reflex application should be able to describe the release from
which it was built and the concrete build that produced it. The information
must be modeled, machine-readable and available through RX platform
reflection. It should also be suitable for a compact human-readable display in
the application home or about view.

The RX design must not depend on Cortex setup internals. In particular, it
must not expose the complete Devrock repository configuration at runtime.

## Existing Cortex mechanism

The Cortex setup process preserves a `RepositoryViewResolution` as modeled
YAML:

```text
setup-info/repository-view-resolution.yaml
```

The resolution contains its terminals and `RepositoryViewSolution` instances.
Each solution contains the repository-view artifact, the resolved repository
view and its dependencies. During installation, the setup information is
copied into the installation.

Platform reflection exposes this file through
`GetRepositoryViewResolution`. The Cortex home servlet traverses the terminal
repository-view solutions, selects views carrying release information, and
renders their artifact coordinates in the footer.

This solves two separate concerns at once:

1. preserving the dependency-resolution context of the setup;
2. deriving a compact release identity for display.

The complete `RepositoryViewResolution` is not an appropriate RX runtime
contract. It is coupled to Devrock's repository model and may contain
repository URLs, filters and other build-time details that are irrelevant or
undesirable at runtime.

## Current RX situation

RX already provides application and module identity through artifact
reflection:

- `RxApplicationContract.applicationArtifactReflection()` identifies the
  application artifact;
- `PlatformReflectionContract.modules()` exposes the loaded modules;
- `GetRxAppInformation` supplies application and module information.

The assembled distribution also contains `packaged-solutions.txt`, which
records the concrete artifact solutions used during assembly. This is useful
build evidence, but it is not yet a release-reflection contract.

The RX home servlet still contains commented Cortex-oriented release display
logic, and `GetPackagingInformation` is currently only a placeholder. These
are useful integration points, but the Cortex repository-view model should not
be revived in RX.

## Target model

Introduce an RX-owned modeled descriptor, provisionally named
`ApplicationReleaseDescriptor`. It represents immutable information about one
assembled application image.

The descriptor has two clearly separated concerns:

1. **release composition**: what was assembled;
2. **build provenance**: which build produced it.

Possible model outline:

```text
ApplicationReleaseDescriptor
  applicationArtifact
  releaseComponents
  packagedSolutions
  buildProvenance

ReleaseComponent
  kind
  artifact
  label

BuildProvenance
  buildSystem
  pipelineName
  pipelineStartedAt
  assembledAt
  runId
  runNumber
  runAttempt
  runUrl
  sourceRepository
  sourceRef
  sourceRevision
  customization
  stage
```

The final names and the necessity of `packagedSolutions` remain design
decisions. A full solution list is valuable for diagnostics and
reproducibility, but the public reflection response may expose only a curated
release view while retaining the complete list in diagnostic output.

### Example configuration

```yaml
applicationArtifact: "proventem.claims.generali:generali-setup#1.2.3"

releaseComponents:
- kind: application
  artifact: "proventem.claims.generali:generali-setup#1.2.3"
  label: "Generali Claims"

buildProvenance:
  buildSystem: github-actions
  pipelineName: "Build server image"
  pipelineStartedAt: 2026-12-04T10:42:17Z
  assembledAt: 2026-12-04T10:47:31Z
  runId: "45526535450"
  runNumber: 812
  runAttempt: 1
  runUrl: "https://github.com/Proventem-Claims-Platform/proventem-pipeline/actions/runs/45526535450"
  sourceRepository: "Proventem-Claims-Platform/proventem.claims.generali"
  sourceRef: "refs/tags/1.2.3"
  sourceRevision: "0123456789abcdef0123456789abcdef01234567"
  customization: generali
  stage: test
```

Timestamps should be modeled instants and serialized as ISO-8601 UTC values.

## Time semantics

The descriptor should avoid a vague singular "pipeline time". At least two
times have distinct meanings:

- `pipelineStartedAt`: when the concrete build execution started;
- `assembledAt`: when the application descriptor was generated immediately
  before application assembly.

`deployedAt` does not belong in this immutable build descriptor. The same image
can be deployed multiple times and to multiple stages. Deployment provenance
should be represented separately, for example through deployment metadata or
a runtime/deployment descriptor.

## Pipeline integration

The pipeline should generate the modeled YAML immediately before
`hc assemble-image`.

The current RX assembly action already:

1. creates a synthetic wrapper application;
2. copies the stage's server application overlay into its resources;
3. runs `hc assemble-image`;
4. reads the resulting `packaged-solutions.txt`;
5. derives the resolved setup artifact and image tag.

The generated release descriptor can therefore be placed into the synthetic
application's `HICONIC-CONF` resources after the stage overlay is copied and
before assembly starts. Normal modeled configuration assembly will then
validate and package it.

The configuration model containing `ApplicationReleaseDescriptor` must be on
the application model path during assembly. The runtime can obtain the
descriptor through the regular RX configuration contract rather than reading
an ad-hoc file.

For GitHub Actions, the following values are directly available or derivable:

- repository, ref and revision;
- workflow name;
- run ID, number and attempt;
- run URL;
- customization and stage inputs;
- assembly time generated by the assembly action.

The pipeline start time should be captured once at the beginning of the
workflow and passed to assembly. The existing compact image-tag timestamp
(`yyMMdd-HHmm`) is not precise or canonical enough for build provenance.

## Runtime exposure

Platform reflection should expose the descriptor through a dedicated request,
or as a well-defined part of application information. A dedicated request
keeps runtime application state separate from immutable build provenance and
allows independent authorization and evolution.

Suggested flow:

```text
pipeline
  -> generated modeled YAML
  -> RX configuration assembly
  -> ApplicationReleaseDescriptor configuration
  -> platform-reflection processor
  -> reflection API / diagnostics / home view
```

The home or about view should present only compact, useful information:

- application/release artifact and version;
- source revision, preferably linked to the commit;
- build time;
- pipeline run, preferably linked to the run.

Detailed component and solution information belongs in platform reflection or
the diagnostic package, not in the home footer.

## Information and security boundaries

The descriptor must not contain:

- repository credentials or credential placeholders;
- complete repository definitions;
- secrets or environment values;
- authentication tokens;
- arbitrary pipeline environment dumps.

Repository coordinates, source refs, commit hashes, build identifiers and
timestamps are intended provenance information. Whether repository and run
URLs are exposed through a public home page must be decided separately from
whether they are preserved internally.

## Open decisions

1. Final model and artifact names.
2. Dedicated reflection request versus inclusion in `RxAppInfo`.
3. Whether the complete packaged-solution list is part of the descriptor or is
   only attached to diagnostics.
4. Which release components are curated for the compact display.
5. Authorization and redaction rules for source repository and pipeline URLs.
6. Whether an image coordinate is recorded. An image digest is only known
   after image creation and publication, so it cannot be injected into the
   pre-assembly descriptor without a second build phase.
7. Representation of deployment provenance as a separate concern.

## Proposed implementation sequence

1. Add the RX-owned configuration and reflection models.
2. Add configuration assembly and round-trip tests for the descriptor.
3. Extend the RX assembly action to generate the descriptor before
   `hc assemble-image`.
4. Verify the generated descriptor and exact artifact coordinates in an
   assembled synthetic application.
5. Expose the descriptor through platform reflection.
6. Add a compact home/about representation.
7. Add the descriptor to diagnostic packages.
