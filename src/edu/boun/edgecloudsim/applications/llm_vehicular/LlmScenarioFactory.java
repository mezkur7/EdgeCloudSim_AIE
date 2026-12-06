/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Scenario Factory
 *
 * Description:  Scenario factory wiring custom VEC components for LLM task offloading
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import edu.boun.edgecloudsim.cloud_server.CloudServerManager;
import edu.boun.edgecloudsim.cloud_server.DefaultCloudServerManager;
import edu.boun.edgecloudsim.core.ScenarioFactory;
import edu.boun.edgecloudsim.edge_client.MobileDeviceManager;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileServerManager;
import edu.boun.edgecloudsim.edge_orchestrator.EdgeOrchestrator;
import edu.boun.edgecloudsim.edge_server.EdgeServerManager;
import edu.boun.edgecloudsim.mobility.MobilityModel;
import edu.boun.edgecloudsim.network.NetworkModel;
import edu.boun.edgecloudsim.task_generator.LoadGeneratorModel;

/**
 * Factory class responsible for instantiating all simulation models
 * for the LLM Vehicular Edge Computing scenario.
 */
public class LlmScenarioFactory implements ScenarioFactory {
    private int numOfMobileDevice;
    private double simulationTime;
    private String orchestratorPolicy;
    private String simulationScenario;

    public LlmScenarioFactory(int _numOfMobileDevice,
            double _simulationTime,
            String _orchestratorPolicy,
            String _simulationScenario) {
        this.numOfMobileDevice = _numOfMobileDevice;
        this.simulationTime = _simulationTime;
        this.orchestratorPolicy = _orchestratorPolicy;
        this.simulationScenario = _simulationScenario;
    }

    @Override
    public LoadGeneratorModel getLoadGeneratorModel() {
        return new LlmLoadGenerator(numOfMobileDevice, simulationTime, simulationScenario);
    }

    @Override
    public EdgeOrchestrator getEdgeOrchestrator() {
        return new LlmEdgeOrchestrator(orchestratorPolicy, simulationScenario);
    }

    @Override
    public MobilityModel getMobilityModel() {
        return new LlmMobilityModel(numOfMobileDevice, simulationTime);
    }

    @Override
    public NetworkModel getNetworkModel() {
        return new LlmNetworkModel(numOfMobileDevice, simulationScenario);
    }

    @Override
    public EdgeServerManager getEdgeServerManager() {
        return new LlmEdgeServerManager();
    }

    @Override
    public CloudServerManager getCloudServerManager() {
        return new DefaultCloudServerManager();
    }

    @Override
    public MobileDeviceManager getMobileDeviceManager() throws Exception {
        return new LlmMobileDeviceManager();
    }

    @Override
    public MobileServerManager getMobileServerManager() {
        return new LlmMobileServerManager(numOfMobileDevice);
    }
}