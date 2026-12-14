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
      List<String> cells = cellChoices(job)
      Set<String> deployed = [] as Set
      List<Map> builds = []
      boolean truncated = false
      for (build in job.getBuilds()) {
        if ((stopAt != null && build.getStartTimeInMillis() < stopAt) || (cells && deployed.containsAll(cells))) {
          break
        }
        if (builds.size() >= maxCellBuilds) {
          truncated = true
          break
        }
        Map map = buildMap(build)
        String cell = map.parameters.CELL_ID instanceof String ? map.parameters.CELL_ID : ''
        if (DeployedVersions.deployOf(map, cell) != null) {
          deployed.add(cell)
        }
        builds.add(map)
      }
      jobs.add([name: job.getName(), builds: builds, truncated: truncated, cells: cells])
    }

    return DeployedVersions.format(DeployedVersions.fromJobs(jobs, env), warnings)
  } catch (Exception exception) {
    warnings.add("DEPLOYED_VERSIONS: cannot read ${folder} ${env}: ${exception}; tests run without a version check".toString())

    return ''
  }
}

/** Returns the choices of the CELL_ID parameter of a job, or null when it has no such choice parameter. */
@NonCPS
List<String> cellChoices(job) {
  def definition = job.getProperty(hudson.model.ParametersDefinitionProperty)?.getParameterDefinition('CELL_ID')

  return definition instanceof hudson.model.ChoiceParameterDefinition ? definition.getChoices().collect { it as String } : null
}

/** Returns the result, start time and parameters of a build. */
@NonCPS
Map buildMap(build) {
  Map parameters = [:]
  for (parameter in (build.getAction(hudson.model.ParametersAction)?.getParameters() ?: [])) {
    parameters[parameter.getName()] = parameter.getValue()
  }

  return [
    result: build.getResult()?.toString(),
    timestamp: build.getStartTimeInMillis(),
    parameters: parameters,
  ]
}
