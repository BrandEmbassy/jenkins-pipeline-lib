package com.brandembassy.deploy

import com.cloudbees.groovy.cps.NonCPS

/**
 * Finds the versions deployed to an environment from the builds of its deploy jobs.
 * Jobs and builds are plain maps, so the rules do not depend on Jenkins:
 * a job is `[name, lastSuccessfulBuild, builds]`, a build is `[result, timestamp, duration, parameters]`.
 */
class DeployedVersions implements Serializable {

  /** Suffix of the jobs that deploy every cell. */
  static final String ALL_CELLS_SUFFIX = '-deploy'

  /** Suffixes of the jobs that deploy only the cell in their CELL_ID parameter. */
  static final List<String> CELL_SUFFIXES = ['-deploy-container', '-deploy-single-cell']

  /** A release version: 3 or 4 numeric parts, e.g. `27.1.409`, `26.4.669.14` or `1.2.13`. */
  static final String RELEASE_VERSION = /^\d+(\.\d+){2,3}$/

  /** Returns `[component, perCell]` for a deploy job of the environment, or null for other jobs. */
  @NonCPS
  static Map deployJob(String name, String env) {
    for (String suffix : CELL_SUFFIXES) {
      String end = "-${env}${suffix}"
      if (name.endsWith(end)) {
        return [component: name.substring(0, name.length() - end.length()), perCell: true]
      }
    }
    String end = "-${env}${ALL_CELLS_SUFFIX}"
    if (name.endsWith(end)) {
      return [component: name.substring(0, name.length() - end.length()), perCell: false]
    }

    return null
  }

  /** Returns the version of a revision without a path, a `<package>@` prefix or a `v` prefix. */
  @NonCPS
  static String versionOf(String revision) {
    String tag = revision.substring(revision.lastIndexOf('/') + 1)
    String version = tag.substring(tag.lastIndexOf('@') + 1)

    return version ==~ /(?i)v\d.*/ ? version.substring(1) : version
  }

  /** Returns the deploy of a successful build that is not a dry run, or null. */
  @NonCPS
  static Map deployOf(Map build, String cell) {
    Map parameters = build.parameters ?: [:]
    def revision = parameters.BUILD_REVISION
    def dryRun = parameters.DRY_RUN
    if (build.result != 'SUCCESS' || !(revision instanceof String) || !revision || dryRun == true || dryRun == 'true') {
      return null
    }

    return [cell: cell, timestamp: build.timestamp as long, duration: (build.duration ?: 0) as long, revision: versionOf(revision)]
  }

  /**
   * Returns the versions by component, oldest deploy first. The last successful all-cells deploy sets every cell;
   * a later successful cell deploy replaces the version of its cell. When the cell builds of the all-cells deploy
   * are visible, they replace it.
   */
  @NonCPS
  static Map<String, List<String>> fromJobs(List<Map> jobs, String env) {
    Map<String, List<Map>> deploys = [:]
    for (Map job : jobs) {
      Map target = deployJob(job.name as String, env)
      if (target == null) {
        continue
      }
      List<Map> found = []
      if (target.perCell) {
        for (Map build : (job.builds ?: [])) {
          String cell = build.parameters?.CELL_ID instanceof String ? build.parameters.CELL_ID : ''
          found.add(deployOf(build, cell))
        }
      } else if (job.lastSuccessfulBuild) {
        found.add(deployOf(job.lastSuccessfulBuild as Map, null))
      }
      found.removeAll { it == null }
      if (found) {
        deploys[target.component] = (deploys[target.component] ?: []) + found
      }
    }

    Map<String, List<String>> versions = [:]
    for (String component : deploys.keySet()) {
      List<Map> newestFirst = deploys[component].sort(false) { a, b -> b.timestamp <=> a.timestamp }
      Map allCells = newestFirst.find { it.cell == null }
      Map<String, Map> byCell = [:]
      for (Map deploy : newestFirst) {
        if (deploy.cell != null && !byCell.containsKey(deploy.cell) && (allCells == null || deploy.timestamp > allCells.timestamp)) {
          byCell[deploy.cell] = deploy
        }
      }
      boolean allCellsSeenInCells = allCells != null && newestFirst.any {
        it.cell != null && it.timestamp >= allCells.timestamp && it.timestamp <= allCells.timestamp + allCells.duration
      }
      List<Map> current = (allCells != null && !allCellsSeenInCells ? [allCells] : []) + byCell.values()
      versions[component] = current.sort(false) { a, b -> a.timestamp <=> b.timestamp }.collect { it.revision }.unique()
    }

    return versions
  }

  /**
   * Formats the versions as `component=version|version,...`, sorted by component.
   * A component with a version that is not a release version is left out, and a warning is added.
   */
  @NonCPS
  static String format(Map<String, List<String>> versions, List<String> warnings) {
    List<String> pairs = []
    for (String component : versions.keySet().sort()) {
      List<String> other = versions[component].findAll { !(it ==~ RELEASE_VERSION) }
      if (other) {
        warnings.add("DEPLOYED_VERSIONS: ${component} runs ${other.join(' and ')}, which is not a release version (a branch build?); tests of ${component} run without a version check".toString())
      } else {
        pairs.add("${component}=${versions[component].join('|')}".toString())
      }
    }

    return pairs.join(',')
  }
}
