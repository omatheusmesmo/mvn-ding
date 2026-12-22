# Releasing

Releases are built, signed and uploaded by GitHub Actions. Nothing is published from a developer machine.

## One-time setup

- The `dev.omatheusmesmo` namespace is verified in the Central Portal.
- The `release` environment accepts only `v*` tags, requires an approval and holds these secrets:
  - `JRELEASER_GPG_PUBLIC_KEY`, `JRELEASER_GPG_SECRET_KEY`, `JRELEASER_GPG_PASSPHRASE`
  - `JRELEASER_MAVENCENTRAL_USERNAME`, `JRELEASER_MAVENCENTRAL_PASSWORD`: a [user token](https://central.sonatype.com/usertoken)
- The public key `F8FAA9B4A369C44C3C1843D2D33EB17CFBB9CB38` is on `keyserver.ubuntu.com` and expires on 2028-12-04.

## Release

1. Make sure CI passed on the commit of `main` to be released.
2. Tag it and push the tag: `git tag v0.2.0 && git push origin v0.2.0`.
3. Approve the `Release` workflow run. It uploads the artifacts to the Central Portal and creates the GitHub Release as a draft.
4. When it finishes, review the deployment in the [Central Portal](https://central.sonatype.com/publishing/deployments) and click **Publish**, or **Drop** to discard it. If you drop it, delete the draft release too.
5. Confirm that the artifact resolves from Maven Central (it can take a while after publishing). This must succeed:
   `curl -sSfI https://repo.maven.apache.org/maven2/dev/omatheusmesmo/mvn-ding/0.2.0/mvn-ding-0.2.0.pom`
6. Only then publish the draft on the [releases page](https://github.com/omatheusmesmo/mvn-ding/releases) (edit the draft, **Publish release**).
7. Bump `main` to the next development version and commit the change:
   `mvn -B -ntp org.codehaus.mojo:versions-maven-plugin:2.25.3:set -DnewVersion=0.3.0-SNAPSHOT -DgenerateBackupPoms=false`
   Set the same version in `docs/fixture/.mvn/extensions.xml`, which CI loads.

A version published to Maven Central cannot be changed or deleted. The workflow only uploads: publishing is always the manual click.

## Reproducible builds

`project.build.outputTimestamp` in `pom.xml` fixes the timestamps inside the jars, so two builds of the same commit with the same JDK are identical. The release workflow sets the version with `-DupdateBuildOutputTimestampPolicy=never`, so the released jars carry the timestamp committed at the tag. The post-release bump updates the property automatically; no edit is needed at release time.
