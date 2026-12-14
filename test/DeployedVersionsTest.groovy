import com.brandembassy.deploy.DeployedVersions

failures = 0

/** Records a failed check without stopping the run. */
void check(String name, actual, expected) {
  if (actual == expected) {
    println "ok   ${name}"
  } else {
    println "FAIL ${name}\n     expected: ${expected}\n     actual:   ${actual}"
    binding.failures++
  }
}

/** A build with the given result, start time and parameters. */
Map build(String result, long timestamp, Map parameters) {
  return [result: result, timestamp: timestamp, parameters: parameters]
}

long dec07 = 1796655365292L
long dec11 = 1796966772335L

List<Map> testJobs = [
  [name: 'backend-test-deploy', builds: [build('SUCCESS', dec07, [BUILD_REVISION: '27.1.470'])]],
  [name: 'backend-test-deploy-container', cells: ['default', '', '001'], builds: [
    build('SUCCESS', dec11 + 5890000L, [BUILD_REVISION: '27.1.591', CELL_ID: 'default']),
    build('FAILURE', dec11 + 136000L, [BUILD_REVISION: '27.1.570', CELL_ID: 'default']),
    build('SUCCESS', dec07 + 1564000L, [BUILD_REVISION: '27.1.470', CELL_ID: '001']),
  ]],
  [name: 'backend-test-deploy-visitors', builds: []],
  [name: 'chat-test-deploy', builds: [build('SUCCESS', dec07, [BUILD_REVISION: '26.3.67'])]],
  [name: 'console-test-deploy-without-switch', builds: [build('SUCCESS', dec11, [BUILD_REVISION: '9.9.9'])]],
  [name: 'chat-staging-deploy', builds: [build('SUCCESS', dec07, [BUILD_REVISION: '26.3.60'])]],
  [name: 'never-deployed-test-deploy', builds: []],
]

[
  ['backend-test-deploy', [component: 'backend', perCell: false]],
  ['backend-test-deploy-container', [component: 'backend', perCell: true]],
  ['lambda-test-deploy-single-cell', [component: 'lambda', perCell: true]],
  ['console-test-deploy-without-switch', null],
  ['backend-test-deploy-visitors', null],
  ['assets-backend-test-deploy-step', null],
  ['backend-staging-deploy', null],
].each { name, expected ->
  check("deployJob ${name}", DeployedVersions.deployJob(name, 'test'), expected)
}

[
  ['27.1.591', '27.1.591'],
  ['origin/feature-branch', 'feature-branch'],
  ['v1.26.198', '1.26.198'],
  ['some-package@1.14.32.1', '1.14.32.1'],
  ['@brandembassy/cxone-channel-guide@2.0.66', '2.0.66'],
  ['refs/tags/v2.0.0.2', '2.0.0.2'],
  ['some-branch', 'some-branch'],
].each { revision, expected ->
  check("versionOf ${revision}", DeployedVersions.versionOf(revision), expected)
}

check('each cell gets its version after a cell deploy',
  DeployedVersions.fromJobs(testJobs, 'test'),
  ['backend': ['27.1.470', '27.1.591'], 'chat': ['26.3.67']])

check('one version after an all-cells deploy that is newer than the cell deploys',
  DeployedVersions.fromJobs([
    [name: 'backend-test-deploy', builds: [build('SUCCESS', dec11 + 9000000L, [BUILD_REVISION: '27.1.600'])]],
    testJobs[1],
  ], 'test'),
  ['backend': ['27.1.600']])

check('a cell that got no cell deploy keeps the all-cells version',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', cells: ['default', '', '001'], builds:
      [build('SUCCESS', dec11 + 9000000L, [BUILD_REVISION: '27.1.600', CELL_ID: '001'])] + testJobs[1].builds],
  ], 'test'),
  ['backend': ['27.1.470', '27.1.591', '27.1.600']])

check('the all-cells version is dropped when every cell got a cell deploy',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', cells: ['default', '', '001'], builds:
      ['default', '', '001'].withIndex().collect { cell, i -> build('SUCCESS', dec11 + i * 1000000L, [BUILD_REVISION: '27.1.591', CELL_ID: cell]) }],
  ], 'test'),
  ['backend': ['27.1.591']])

check('the all-cells version is kept when the cells are not known',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', builds:
      ['default', '', '001'].withIndex().collect { cell, i -> build('SUCCESS', dec11 + i * 1000000L, [BUILD_REVISION: '27.1.591', CELL_ID: cell]) }],
  ], 'test'),
  ['backend': ['27.1.470', '27.1.591']])

check('a cell deploy that starts with the all-cells deploy counts for its cell',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', cells: ['default', '001'], builds: [
      build('SUCCESS', dec11, [BUILD_REVISION: '27.1.591', CELL_ID: 'default']),
      build('SUCCESS', dec07, [BUILD_REVISION: '27.1.471', CELL_ID: '001']),
    ]],
  ], 'test'),
  ['backend': ['27.1.471', '27.1.591']])

check('a cell that is not a CELL_ID choice is ignored',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', cells: ['default'], builds: [
      build('SUCCESS', dec11, [BUILD_REVISION: '27.1.591', CELL_ID: 'default']),
      build('SUCCESS', dec11 - 1000L, [BUILD_REVISION: '27.1.500', CELL_ID: 'removed']),
    ]],
  ], 'test'),
  ['backend': ['27.1.591']])

[true, 'true'].each { dryRun ->
  check("a dry run (DRY_RUN ${dryRun.inspect()}) is not a deploy",
    DeployedVersions.fromJobs([
      testJobs[0],
      [name: 'backend-test-deploy-container', builds:
        [build('SUCCESS', dec11 + 9000000L, [BUILD_REVISION: '27.1.400', CELL_ID: 'default', DRY_RUN: dryRun])] + testJobs[1].builds],
    ], 'test'),
    ['backend': ['27.1.470', '27.1.591']])
}

check('the cell deploys are used when no all-cells deploy is known',
  DeployedVersions.fromJobs([testJobs[1]], 'test'),
  ['backend': ['27.1.470', '27.1.591']])

check('a failed all-cells deploy is skipped for the newest successful one',
  DeployedVersions.fromJobs([
    [name: 'backend-test-deploy', builds: [
      build('FAILURE', dec11, [BUILD_REVISION: '27.1.570']),
      build('SUCCESS', dec07, [BUILD_REVISION: '27.1.470']),
    ]],
  ], 'test'),
  ['backend': ['27.1.470']])

check('an unstable current deploy makes the version unknown',
  DeployedVersions.fromJobs([
    [name: 'backend-test-deploy', builds: [build('UNSTABLE', dec11, [BUILD_REVISION: '27.1.591'])]],
    [name: 'chat-test-deploy-container', builds: [build('UNSTABLE', dec11, [BUILD_REVISION: '26.3.70', CELL_ID: 'default'])]],
  ], 'test'),
  ['backend': null, 'chat': null])

check('a cell job not read back to the all-cells deploy makes the version unknown',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', truncated: true, builds:
      (1..30).collect { i -> build('SUCCESS', dec11 + i * 1000L, [BUILD_REVISION: '27.1.591', CELL_ID: ['default', '', '001'][i % 3]]) }],
  ], 'test'),
  ['backend': null])

check('a cell job not read to the end makes the version unknown also without an all-cells deploy',
  DeployedVersions.fromJobs([
    [name: 'backend-test-deploy-container', truncated: true, cells: ['default', '001'], builds:
      [build('SUCCESS', dec11, [BUILD_REVISION: '27.1.591', CELL_ID: 'default'])]],
  ], 'test'),
  ['backend': null])

check('a cell job not read to the end is fine when every cell got a cell deploy',
  DeployedVersions.fromJobs([
    testJobs[0],
    [name: 'backend-test-deploy-container', truncated: true, cells: ['default', '001'], builds: [
      build('SUCCESS', dec11 + 1000L, [BUILD_REVISION: '27.1.591', CELL_ID: '001']),
      build('SUCCESS', dec11, [BUILD_REVISION: '27.1.591', CELL_ID: 'default']),
    ]],
  ], 'test'),
  ['backend': ['27.1.591']])

List<String> unknownWarnings = []
check('format leaves out an unknown version',
  DeployedVersions.format(['backend': null, 'chat': ['26.3.67']], unknownWarnings), 'chat=26.3.67')
check('format warns for an unknown version', unknownWarnings,
  ['DEPLOYED_VERSIONS: the version of backend is unknown (an unstable deploy, or too many cell deploys to read); tests of backend run without a version check'])

List<String> warnings = []
check('format sorts, joins the cells and leaves out a branch build',
  DeployedVersions.format(DeployedVersions.fromJobs([
    [name: 'backend-dev-deploy', builds: [build('SUCCESS', dec11, [BUILD_REVISION: 'origin/feature-branch'])]],
    [name: 'chat-dev-deploy', builds: [build('SUCCESS', dec11, [BUILD_REVISION: '26.3.85'])]],
    [name: 'bot-dev-deploy', builds: [build('SUCCESS', dec11, [BUILD_REVISION: '5.8.513'])]],
    [name: 'guide-dev-deploy', builds: [build('SUCCESS', dec11, [BUILD_REVISION: 'guide-package@2.10.29.1'])]],
  ], 'dev'), warnings),
  'bot=5.8.513,chat=26.3.85,guide=2.10.29.1')
check('format warns for the branch build', warnings,
  ['DEPLOYED_VERSIONS: backend runs feature-branch, which is not a release version (a branch build?); tests of backend run without a version check'])
check('format joins the versions of the cells',
  DeployedVersions.format(DeployedVersions.fromJobs(testJobs, 'test'), []),
  'backend=27.1.470|27.1.591,chat=26.3.67')

if (binding.failures > 0) {
  println "${binding.failures} check(s) failed"
  System.exit(1)
}
println 'all checks passed'
