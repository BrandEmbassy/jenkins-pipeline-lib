import com.brandembassy.deploy.DeployedVersions

/**
 * `getDeployedVersions` returns the versions deployed to an environment, e.g. `backend=27.1.470|27.1.591,chat=26.3.67`.
 * It reads the deploy jobs `<component>-<env>-deploy` of the folder and their cell jobs. It never fails: on an error it returns ''.
 */
def call(String folder, String env, int maxCellBuilds = 300) {
  List<String> warnings = []
  String value = readDeployedVersions(folder, env, maxCellBuilds, warnings)
  for (String warning : warnings) {
    echo(warning)
  }

  return value
}

/** Reads the deploy jobs of the folder from Jenkins: the all-cells jobs first, then the cell jobs back to the all-cells deploy. */
@NonCPS
String readDeployedVersions(String folder, String env, int maxCellBuilds, List<String> warnings) {
  try {
    def item = jenkins.model.Jenkins.instance.getItemByFullName(folder)
    if (item == null) {
      warnings.add("DEPLOYED_VERSIONS: no Jenkins folder ${folder}; tests run without a version check".toString())

      return ''
    }
    List deployJobs = item.getItems().findAll { it instanceof hudson.model.Job && DeployedVersions.deployJob(it.getName(), env) != null }
    List<Map> jobs = []
    Map<String, Long> allCellsStart = [:]
    for (job in deployJobs.findAll { !DeployedVersions.deployJob(it.getName(), env).perCell }) {
      List<Map> builds = []
      for (build in job.getBuilds().limit(50)) {
        Map map = buildMap(build)
        Map deploy = DeployedVersions.deployOf(map, null)
        if (deploy != null) {
          builds.add(map)
          allCellsStart[DeployedVersions.deployJob(job.getName(), env).component as String] = deploy.timestamp as Long
          break
        }
      }
      jobs.add([name: job.getName(), builds: builds])
    }
    for (job in deployJobs.findAll { DeployedVersions.deployJob(it.getName(), env).perCell }) {
      Long stopAt = allCellsStart[DeployedVersions.deployJob(job.getName(), env).component as String]
      List<Map> builds = []
      boolean truncated = false
      for (build in job.getBuilds()) {
        if (stopAt != null && build.getStartTimeInMillis() < stopAt) {
          break
        }
        if (builds.size() >= maxCellBuilds) {
          truncated = true
          break
        }
        builds.add(buildMap(build))
      }
      jobs.add([name: job.getName(), builds: builds, truncated: truncated])
    }

    return DeployedVersions.format(DeployedVersions.fromJobs(jobs, env), warnings)
  } catch (Exception exception) {
    warnings.add("DEPLOYED_VERSIONS: cannot read ${folder} ${env}: ${exception}; tests run without a version check".toString())

    return ''
  }
}

/** Returns the result, start time, duration and parameters of a build. */
@NonCPS
Map buildMap(build) {
  Map parameters = [:]
  for (parameter in (build.getAction(hudson.model.ParametersAction)?.getParameters() ?: [])) {
    parameters[parameter.getName()] = parameter.getValue()
  }

  return [
    result: build.getResult()?.toString(),
    timestamp: build.getStartTimeInMillis(),
    duration: build.getDuration(),
    parameters: parameters,
  ]
}
