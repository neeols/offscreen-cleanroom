# Offscreen release keys

Verify the initial public key fingerprints with the maintainer before trusting these files.

- SSH principal: `neeols`
- SSH fingerprint: `SHA256:RwEs0csEiVrKb9VcDA79m1cKw2lUKRZhl3kJraPmXiI`
- Minisign key ID: `B353658FCB225524`
- Minisign public-key file SHA-256: `7a38b05d106832fed36f8262a7cc2c3d1269125af2f061b798a51bc355f512f9`

Use the tag, its commit ID, and the downloaded file to check a release.

```sh
git -c gpg.format=ssh -c gpg.ssh.allowedSignersFile=release-trust/allowed-signers tag -v TAG
minisign -Vm SHA256SUMS -p release-trust/minisign.pub
sha256sum --check SHA256SUMS
gh attestation verify FILE --repo neeols/offscreen-cleanroom \
  --signer-workflow neeols/offscreen-cleanroom/.github/workflows/release.yml \
  --predicate-type https://neeols.github.io/release-provenance/signed-tag/v1 \
  --format json --jq '.[].verificationResult.statement.predicate'
```

Replace `FILE` and `TAG` with the artifact filename and release tag. For every artifact, check that the attestation reports this repository, `refs/tags/TAG`, the commit returned by `git rev-parse TAG^{commit}`, and the tag object returned by `git rev-parse TAG`. GitHub records the workflow revision separately from the signed source tag when a maintainer dispatches the build.
