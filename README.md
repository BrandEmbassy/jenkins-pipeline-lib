# Shared library for Jenkins scripted pipelines

## Jenkins configuration

In section _Administration_ > _System Configuration_ > _Global Pipeline Libraries_ configure new library:

- _Name_: some desired name of library, this name can be used in pipelines to include library using `@Library` 
  annotation;
- _Default version_: branch or tag identifier, e.g. `master`;
- _Load implicitly_: check if you want to load this library implicitly to all scripts, so they do not need to load it 
  using `@Library` annotation;
- _Allow default version to be overridden_: allow to override _Default version_ using `@Library` annotation;
- _Retrieval method_
  - check _Modern SCM_;
  - check _Git_: **DO NOT USE** _GitHub source_, as there is currently bug;
  - _Project Repository_: `https://github.com/BrandEmbassy/jenkins-pipeline-lib`;


## Library

### statement `when`

Statement `when` can be used instead of simple `if` statement inside of `stage` block, to execute statements only if
given expression evaluates `true`. Anyway it will mark parent `stage` as skipped.

Example:

```groovy
stage('test') {
  when (SKIP_TESTS == 'false') {
    build(job: 'unit-tests')
  }
}
```

Stage `test` will be still visible to pipeline graph and Blue Ocean, but it will be marked as skipped, so it will not
be displayed as green with duration.


### step `getDeployedVersions`

Returns the versions deployed to an environment, read from the build history of its deploy jobs. A test pipeline can
pass the value to its tests, so that tests for a change that is not deployed yet are skipped. It needs no credentials,
because it runs inside Jenkins.

```groovy
def deployedVersions = getDeployedVersions('my-folder', 'test')
// 'backend=27.1.470|27.1.591,chat=26.3.67'
build(job: 'my-folder/some-test', parameters: [string(name: 'DEPLOYED_VERSIONS', value: deployedVersions)])
```

- It reads every job `<component>-<env>-deploy` of the folder, so it works for every component.
- `<component>-<env>-deploy` deploys every cell. `-deploy-container` and `-deploy-single-cell` deploy only the cell in
  `CELL_ID`. The last successful all-cells deploy sets every cell, and a later successful cell deploy replaces the
  version of its cell. When the cells run different versions, `|` separates them. A `DRY_RUN` build does not count.
- A `<package>@` prefix and a `v` prefix are removed from the version. A component whose version does not have 3 or 4
  numeric parts, for example a branch build, is left out with a message in the build log.
- It never fails the build: when the folder cannot be read, it returns an empty value.
- The last 30 builds of each cell job are read (third argument). When the cell builds of the last all-cells deploy are
  older, its version stays in the list together with the newer cell versions.

Run the tests with:

```bash
docker run --rm -v "$PWD":/w -w /w groovy:4.0.25-jdk17-alpine groovy -cp src:test/stubs test/DeployedVersionsTest.groovy
```
