import com.brandembassy.deploy.DeployedVersions

/**
 * `getDeployedVersions` returns the versions deployed to an environment, e.g. `backend=27.1.470|27.1.591,chat=26.3.67`.
 * It reads the deploy jobs `<component>-<env>-deploy` of the folder and their cell jobs. It never fails: on an error it returns ''.
 */
def call(String folder, String env, int cellBuilds = 30) {
  List<String> warnings = []
  String value = readDeployedVersions(folder, env, cellBuilds, warnings)
  for (String warning : warnings) {
    echo(warning)
  }

  return value
}

/** Reads the deploy jobs of the folder from Jenkins. */
@NonCPS
String readDeployedVersions(String folder, String env, int cellBuilds, List<String> warnings) {
  try {
    def item = jenkins.model.Jenkins.instance.getItemByFullName(folder)
    if (item == null) {
      warnings.add("DEPLOYED_VERSIONS: no Jenkins folder ${folder}; tests run without a version check".toString())

      return ''
    }
    List<Map> jobs = []
    for (job in item.getItems()) {
      if (!(job instanceof hudson.model.Job)) {
        continue
      }
      Map target = DeployedVersions.deployJob(job.getName(), env)
      if (target == null) {
        continue
      }
      if (target.perCell) {
        jobs.add([name: job.getName(), builds: job.getBuilds().limit(cellBuilds).collect { buildMap(it) }])
      } else {
        def lastSuccessful = job.getLastSuccessfulBuild()
        jobs.add([name: job.getName(), lastSuccessfulBuild: lastSuccessful ? buildMap(lastSuccessful) : null])
      }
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
