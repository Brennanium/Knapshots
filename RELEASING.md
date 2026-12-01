# Preparing a Knapshots release

All steps below are local checks. They do not upload a deployment to Maven Central or publish a GitHub release.

1. Build a release-shaped adapter using `ci/bundled-adapter-build-matrix`, as in the `Verify release candidate offline` workflow. Keep the resulting ZIP and test that same candidate against the supported IDE builds.
2. Run the independent consumer and artifact checks with the release version and the adapter ZIP:

   ```sh
   ./gradlew check verifyReleaseConsumer docsBuild \
     -Pknapshots.releaseAdapterArchive=/path/to/knapshots-adapter.zip
   ```

   `verifyReleaseConsumer` uses the local Maven repository, verifies the bundled adapter, and runs the compiler matrix. It does not contact Maven Central.
3. To test signing without touching a personal key, create a disposable OpenPGP key in a temporary `GNUPGHOME`. Supply its ASCII-armored secret key as `ORG_GRADLE_PROJECT_signingInMemoryKey` and its passphrase as `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` (empty for an unprotected test key). Never print or commit the secret key. Build an offline bundle using a fresh, empty staging directory:

   ```sh
   ./gradlew assembleCentralBundle \
     -PVERSION_NAME=0.1.0 \
     -Pknapshots.releaseSigning=true \
     -Pknapshots.centralStaging=/path/to/empty-staging-directory \
     -Pknapshots.releaseAdapterArchive=/path/to/knapshots-adapter.zip \
     --no-configuration-cache
   ```

   Export the corresponding **public** key to a binary keyring, then verify the bundle:

   ```sh
   python3 scripts/verify-central-bundle.py \
     build/central-bundle/knapshots-0.1.0-central-bundle.zip \
     --version 0.1.0 --keyring /path/to/public-keyring.gpg \
     --candidate-repository /path/to/tested-maven-repository
   ```

   The verifier checks coordinates, POM metadata, source and API documentation JARs, checksums, signatures, snapshot dependencies, plugin markers, and the adapter inside the runner JAR. `--candidate-repository` compares every artifact byte-for-byte with the repository that was tested; preserve that repository before any subsequent builds can overwrite it. Run its regression tests with `python3 -m unittest scripts/test_verify_central_bundle.py`.
4. Run the `Verify release candidate offline` workflow for the exact commit. It builds one candidate repository, checks a signed bundle against that repository, and sends that same repository to its IDE and KPaths jobs. The workflow uses a disposable test key: its bundle is **not** a release artifact and must never be uploaded. It does not use publishing credentials. Its default IDE matrix covers Rabbit builds; Quail can be added to the workflow's IDE input when its current nested-case issue is acceptable for the intended support statement.

Actual release signing requires the real key and a verified public key on a keyserver. A test bundle must be rebuilt and independently verified with the real release key before uploading. Maven Central credentials, the final upload/review process, release tag, GitHub release, and documentation deployment remain separate release steps.
