# Release signing policy

Applies to future public releases of this project, including JARs, desktop tools,
source archives and distribution kits. Existing published releases are unchanged.

## Required before publication

1. Select the final source revision and complete the project's required checks.
   Create an annotated, SSH-signed release tag for that exact revision. Verify the
   signature against the maintainer's published SSH signing identity. A signature
   does not replace source review or runtime acceptance.
2. Build the release artifacts in the project's GitHub Actions release workflow
   from that tag. Generate GitHub artifact attestations for the exact final public
   artifacts. Verify the expected repository, workflow identity, source revision,
   tag and artifact digest before accepting the attestation. A local build must
   not be described as a GitHub-attested build; stage it until the required workflow
   has produced and attested the final release bytes.
3. Write a SHA256SUMS manifest listing every public downloadable release artifact,
   including production, sources, Javadoc and other distributed archives. Use
   SHA-256, unambiguous relative filenames and no local absolute paths. Sign the
   final manifest with the project's Minisign release key, producing
   SHA256SUMS.minisig. Existing SHA256SUMS.txt naming may be retained consistently.
   Individual artifact signatures may be supplied in addition to the signed manifest.
4. Verify the manifest signature with the published public key, every listed file's
   SHA-256, the tag signature and the artifact attestations. Verify downloaded
   public assets again after uploading. Any artifact change requires new hashes,
   a new manifest signature and attestations for the changed bytes. Never overwrite
   an existing release tag or silently replace an already published artifact.
5. Publish the manifest, its detached signature, artifact attestation bundles or
   accessible verification records, and concise verification instructions beside
   the release. Publish the project's Minisign public key and its fingerprint in
   stable project-controlled locations, with a separately verifiable trust anchor.
   Document the SSH signing identity separately. A key downloaded beside a file
   without an independent trust check is not sufficient publisher authentication.

Publication is blocked when any required signature, identity, attestation or hash
check is missing or fails. Keep the release staged and report the exact missing
setup or failure. Do not invent keys, fingerprints, workflows or verification
results. This policy does not authorize commits, tags, uploads or publication by
itself; follow the owner's authorization for those actions.

## Keys and release tooling

Use a dedicated Minisign release key per project, separate from SSH tag-signing
keys and authentication credentials. Keep private keys and recovery material out
of repositories, public archives, logs and artifacts. Store release keys outside
ordinary build jobs; release signing is a deliberate approval step. Document key
backup, rotation and revocation through the project's trusted publication channels.
Never silently replace a pinned public key.

Retain signing independently required by a distribution channel, such as Maven
Central's signing requirements. Minisign does not replace those requirements.
Pin release actions and tools to reviewed revisions/versions. Give workflows only
necessary permissions and never expose release credentials to untrusted pull
requests. Confirm the hosting plan supports artifact attestations before release;
unsupported hosting is a release blocker, not grounds for an undocumented bypass.

Public verification metadata describes the project, source, workflow and artifacts.
Do not add AI branding, assistant names, conversation identifiers or AI-use markers
in signing comments, tag messages, workflow names or custom attestation fields.
Preserve accurate mandatory attribution and the provenance actually emitted by the
build platform; do not falsify identities or strip required legal notices.

## Verification instructions to provide with each release

Verify the SSH tag using the published allowed-signers identity. Verify GitHub
artifact attestations with the documented expected repository/workflow policy.
Verify SHA256SUMS.minisig against the previously trusted Minisign public key, then
check the downloaded artifacts against SHA256SUMS. Publish real filenames, public
identities and commands when those are configured; do not ship placeholder values.

This document records the release requirement. Its presence alone does not mean
keys, GitHub workflows or release verification have been configured or passed.

## Prepare an attested JAR build

Use the release workflow on a version tag such as `v0.1.1` that matches the version in
`mcmod.info`. Set the repository variable `RELEASE_ALLOWED_SIGNERS` to the maintainer's
verified OpenSSH allowed-signers entry. The build checks the SSH signature, builds the
four JARs, and collects them with SHA256SUMS. A separate job verifies the file hashes
and attests the JARs. The workflow leaves the files under Actions for review.

Before uploading, verify the workflow attestations and sign the final checksum
manifest with this project's Minisign key. Verify that signature against the trusted
public key. Check the GitHub plan before relying on attestations in a private
repository. Additional download archives need the same provenance and checksum
verification as the primary JAR.
