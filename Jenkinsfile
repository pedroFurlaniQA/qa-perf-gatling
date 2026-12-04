// Jenkins pipeline: unit tests -> load test -> report archived with the build.
// Needs a Linux agent with JDK 17+ (or swap `agent any` for the Docker agent below).
//
// The parameters become environment variables (PROFILE, USERS, RATE...), which the
// simulations read directly: nothing is interpolated into the shell command.
pipeline {
  agent any
  // agent { docker { image 'eclipse-temurin:25-jdk' } }

  options {
    timeout(time: 60, unit: 'MINUTES')
    buildDiscarder(logRotator(numToKeepStr: '30'))
    disableConcurrentBuilds()
  }

  parameters {
    choice(name: 'SIMULATION', choices: ['perf.simulations.SmokeSimulation', 'perf.simulations.EcommerceSimulation', 'perf.simulations.ExampleSimulation'], description: 'Simulation class to run')
    choice(name: 'PROFILE', choices: ['smoke', 'load', 'stress', 'spike'], description: 'Load shape')
    string(name: 'BASE_URL', defaultValue: 'https://api-ecomm.gatling.io', description: 'API under test')
    string(name: 'USERS', defaultValue: '1', description: 'smoke: users at once / spike: users in the burst')
    string(name: 'RATE', defaultValue: '2', description: 'load, stress, spike: new users per second')
    string(name: 'RAMP_SECONDS', defaultValue: '10', description: 'Ramp-up time')
    string(name: 'DURATION_SECONDS', defaultValue: '30', description: 'Time at the target rate')
    string(name: 'P95_MS', defaultValue: '3000', description: 'Fail the build if p95 response time is above this')
    string(name: 'MAX_ERROR_PERCENT', defaultValue: '1', description: 'Fail the build if more requests than this fail')
  }

  environment {
    MAVEN_ARGS = '-B --no-transfer-progress'
  }

  stages {
    stage('Unit + integration tests') {
      steps {
        sh 'chmod +x mvnw && ./mvnw test'
      }
      post {
        always { junit allowEmptyResults: true, testResults: 'target/scalatest-reports/*.xml' }
      }
    }

    stage('Load test') {
      steps {
        sh './mvnw gatling:test -Dgatling.simulationClass="$SIMULATION"'
      }
    }
  }

  post {
    always {
      archiveArtifacts artifacts: 'target/gatling/**', allowEmptyArchive: true
      // With the Gatling Jenkins plugin installed, this adds trend charts across builds:
      // gatlingArchive()
    }
  }
}
