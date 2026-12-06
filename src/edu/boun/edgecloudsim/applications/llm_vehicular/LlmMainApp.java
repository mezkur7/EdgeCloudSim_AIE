/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Application
 *
 * Description:  Main entry point for LLM Task Offloading in Vehicular Edge Computing
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Calendar;
import java.util.Date;

import org.cloudbus.cloudsim.Log;
import org.cloudbus.cloudsim.core.CloudSim;

import edu.boun.edgecloudsim.core.ScenarioFactory;
import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.utils.SimLogger;
import edu.boun.edgecloudsim.utils.SimUtils;

/**
 * Command-line entry point for the LLM vehicular edge computing application.
 */
public class LlmMainApp {

	/**
	 * Creates an entry-point object; invoking {@link #main(String[])} is preferred.
	 */
	public LlmMainApp() {
	}

	/**
	 * Main entry point for the LLM vehicular edge computing simulation.
	 * Configures and runs simulation scenarios with different policies and vehicle
	 * counts.
	 *
	 * @param args command line arguments: [configFile, edgeDevicesFile,
	 *             applicationsFile, outputFolder, iterationNumber]
	 */
	public static void main(String[] args) {
		// Disable CloudSim library console output to reduce noise
		Log.disable();

		// Enable console and file output for this application
		SimLogger.enablePrintLog();

		// Default simulation parameters
		int iterationNumber = 1;
		String configFile = "";
		String outputFolder = "";
		String edgeDevicesFile = "";
		String applicationsFile = "";

		// Parse command line arguments if provided
		if (args.length == 5) {
			configFile = args[0];
			edgeDevicesFile = args[1];
			applicationsFile = args[2];
			outputFolder = args[3];
			iterationNumber = Integer.parseInt(args[4]);
		} else {
			// Use default configuration files if no arguments provided
			SimLogger.printLine(
					"Simulation setting file, output folder and iteration number are not provided! Using default ones...");
			String configName = "default";
			configFile = "scripts/llm_vehicular/config/" + configName + "_config.properties";
			applicationsFile = "scripts/llm_vehicular/config/applications.xml";
			edgeDevicesFile = "scripts/llm_vehicular/config/edge_devices.xml";
			outputFolder = "sim_results/ite" + iterationNumber;
		}

		// Load simulation settings from configuration files
		SimSettings SS = SimSettings.getInstance();
		if (SS.initialize(configFile, edgeDevicesFile, applicationsFile) == false) {
			SimLogger.printLine("cannot initialize simulation settings!");
			System.exit(1);
		}

		// Setup output logging if enabled
		if (SS.getFileLoggingEnabled()) {
			SimUtils.cleanOutputFolder(outputFolder);
			SimLogger.enableFileLog();
		}

		// Log simulation start time
		DateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
		Date SimulationStartDate = Calendar.getInstance().getTime();
		String now = df.format(SimulationStartDate);
		SimLogger.printLine("Simulation started at " + now);
		SimLogger.printLine("Simulation seed: " + SimUtils.getSeed());
		SimLogger.printLine("----------------------------------------------------------------------");

		// Initialize Weka ML models only if the weka folder exists in config directory
		Path configPath = Paths.get(configFile).toAbsolutePath().normalize();
		Path configDirectory = configPath.getParent();
		if (configDirectory == null) {
			throw new IllegalArgumentException("Configuration file must have a parent directory: " + configFile);
		}
		Path wekaModelsPath = configDirectory.resolve("weka");
		if (Files.exists(wekaModelsPath) && Files.isDirectory(wekaModelsPath)) {
			WekaWrapper.getInstance().initialize("MultilayerPerceptron", "LinearRegression", wekaModelsPath.toString());
		}

		// Run simulation scenarios with different configurations
		// Iterate through: vehicle counts -> scenarios -> orchestration policies
		for (int i = SS.getMinNumOfMobileDev(); i <= SS.getMaxNumOfMobileDev(); i += SS.getMobileDevCounterSize()) {
			for (int s = 0; s < SS.getSimulationScenarios().length; s++) {
				for (int p = 0; p < SS.getOrchestratorPolicies().length; p++) {
					mainHelper(outputFolder, SS.getSimulationScenarios()[s], SS.getOrchestratorPolicies()[p],
							iterationNumber, i);
				}
			}
		}

		Date SimulationEndDate = Calendar.getInstance().getTime();
		now = df.format(SimulationEndDate);
		SimLogger.printLine("Simulation finished at " + now + ". It took "
				+ SimUtils.getTimeDifference(SimulationStartDate, SimulationEndDate));
	}

	/**
	 * Helper method to run individual simulation scenarios
	 * 
	 * @param outputFolder       Directory for simulation results
	 * @param simulationScenario Network scenario (e.g., "LLM_HIGHWAY_SCENARIO")
	 * @param orchestratorPolicy Task orchestration policy (e.g.,
	 *                           "MOBILITY_LLM_AWARE", "MAB", "GAME_THEORY")
	 * @param iterationNumber    Current iteration for statistical averaging
	 * @param numOfMobileDevice  Number of vehicles in simulation
	 */
	public static void mainHelper(String outputFolder, String simulationScenario, String orchestratorPolicy,
			int iterationNumber, int numOfMobileDevice) {
		DateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
		Date ScenarioStartDate = Calendar.getInstance().getTime();
		String now = df.format(ScenarioStartDate);
		SimSettings SS = SimSettings.getInstance();

		// Log scenario details
		SimLogger.printLine("Scenario started at " + now);
		SimLogger.printLine("Scenario: " + simulationScenario + " - Policy: " + orchestratorPolicy + " - #iteration: "
				+ iterationNumber);
		SimLogger.printLine("Duration: " + SS.getSimulationTime() / 60 + " min (warm up period: "
				+ SS.getWarmUpPeriod() / 60 + " min) - #vehicles: " + numOfMobileDevice);
		SimLogger.getInstance().simStarted(outputFolder,
				"SIMRESULT_" + simulationScenario + "_" + orchestratorPolicy + "_" + numOfMobileDevice + "DEVICES");

		try {
			// Initialize CloudSim simulation framework
			int num_user = 2; // number of grid users
			Calendar calendar = Calendar.getInstance();
			boolean trace_flag = false; // mean trace events

			CloudSim.init(num_user, calendar, trace_flag, 0.01);

			// Create scenario factory for LLM vehicular edge computing simulation
			ScenarioFactory llmFactory = new LlmScenarioFactory(numOfMobileDevice, SS.getSimulationTime(),
					orchestratorPolicy, simulationScenario);

			// Create simulation manager with LLM vehicular-specific components
			SimManager manager = new SimManager(llmFactory, numOfMobileDevice, simulationScenario,
					orchestratorPolicy);

			// Setup AI trainer mode if specified (for machine learning model training)
			if (orchestratorPolicy.equals("AI_TRAINER")) {
				SimLogger.disableFileLog();
				((LlmEdgeOrchestrator) manager.getEdgeOrchestrator()).openTrainerOutputFile();
			}

			// Execute the simulation
			manager.startSimulation();

			// Close AI trainer output file if needed
			if (orchestratorPolicy.equals("AI_TRAINER")) {
				((LlmEdgeOrchestrator) manager.getEdgeOrchestrator()).closeTrainerOutputFile();
			}
		} catch (Exception e) {
			SimLogger.printLine("The simulation has been terminated due to an unexpected error");
			e.printStackTrace();
			System.exit(1);
		}

		// Log scenario completion
		Date ScenarioEndDate = Calendar.getInstance().getTime();
		now = df.format(ScenarioEndDate);
		SimLogger.printLine("Scenario finished at " + now + ". It took "
				+ SimUtils.getTimeDifference(ScenarioStartDate, ScenarioEndDate));
		SimLogger.printLine("----------------------------------------------------------------------");
	}
}