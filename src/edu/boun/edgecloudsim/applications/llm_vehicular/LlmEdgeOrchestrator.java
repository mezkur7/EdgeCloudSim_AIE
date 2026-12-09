/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Edge Orchestrator
 *
 * Description:  Mobility & Context-Aware LLM Task Offloading Orchestrator
 *               supporting Local OBU, RSU Edge, Cloud via RSU, and Cloud via CN.
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import java.util.List;

import org.cloudbus.cloudsim.Vm;
import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.SimEvent;

import edu.boun.edgecloudsim.cloud_server.CloudVM;
import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.edge_client.Task;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileVM;
import edu.boun.edgecloudsim.edge_orchestrator.EdgeOrchestrator;
import edu.boun.edgecloudsim.edge_server.EdgeVM;
import edu.boun.edgecloudsim.utils.SimLogger;
import edu.boun.edgecloudsim.utils.SimUtils;

public class LlmEdgeOrchestrator extends EdgeOrchestrator {
    // Offloading Destination Constants
    public static final int LOCAL_OBU = 0;
    public static final int EDGE_RSU = 1;
    public static final int CLOUD_VIA_RSU = 2;
    public static final int CLOUD_VIA_CN = 3;

    // EdgeCloudSim Datacenter Type Constants (aligned with SimSettings)
    public static final int LOCAL_OBU_DATACENTER_ID = 0;
    public static final int EDGE_DATACENTER_ID = 1;
    public static final int CLOUD_DATACENTER_VIA_RSU = 2;
    public static final int CLOUD_DATACENTER_VIA_CN = 3;

    // Highway geometry constants (matching sample_app5: 40 RSUs over 16 km -> 400m
    // spacing)
    private static final double RSU_COVERAGE_METERS = 400.0;

    private int numberOfHost;
    private OrchestratorStatisticLogger statisticLogger;
    private OrchestratorTrainerLogger trainerLogger;

    private MultiArmedBanditHelper mabHelper;
    private GameTheoryHelper gameTheoryHelper;

    public LlmEdgeOrchestrator(String _policy, String _simScenario) {
        super(_policy, _simScenario);
    }

    @Override
    public void initialize() {
        numberOfHost = SimSettings.getInstance().getNumOfEdgeHosts();

        statisticLogger = new OrchestratorStatisticLogger();
        trainerLogger = new OrchestratorTrainerLogger();

        // Initialize competitor helpers for 3 remote candidates (RSU, Cloud via RSU,
        // Cloud via CN)
        double minTaskLength = Double.MAX_VALUE;
        double maxTaskLength = 0;
        for (int i = 0; i < SimSettings.getInstance().getTaskLookUpTable().length; i++) {
            double length = SimSettings.getInstance().getTaskLookUpTable()[i][7];
            if (length < minTaskLength)
                minTaskLength = length;
            if (length > maxTaskLength)
                maxTaskLength = length;
        }
        mabHelper = new MultiArmedBanditHelper(minTaskLength, maxTaskLength);
        gameTheoryHelper = null;
    }

    private GameTheoryHelper getGameTheoryHelper() {
        if (gameTheoryHelper == null) {
            gameTheoryHelper = new GameTheoryHelper(0, 20, SimManager.getInstance().getNumOfMobileDevice());
        }
        return gameTheoryHelper;
    }

    @Override
    public int getDeviceToOffload(Task task) {
        int result = EDGE_RSU;

        // 1. Proposed Algorithm: Mobility- & Latency-Aware LLM Orchestrator
        if (policy.equals("MOBILITY_LLM_AWARE")) {
            result = selectLlmMobilityAwareTarget(task);
        }
        // 2. Pure Baselines
        else if (policy.equals("ONLY_LOCAL")) {
            result = LOCAL_OBU;
        } else if (policy.equals("ONLY_EDGE")) {
            result = EDGE_RSU;
        } else if (policy.equals("ONLY_CLOUD_CN")) {
            result = CLOUD_VIA_CN;
        }
        // 3. Competitor Algorithms
        else if (policy.equals("RANDOM")) {
            double randomNumber = SimUtils.getRandomDoubleNumber(0, 1);
            if (randomNumber < 0.25)
                result = LOCAL_OBU;
            else if (randomNumber < 0.50)
                result = EDGE_RSU;
            else if (randomNumber < 0.75)
                result = CLOUD_VIA_RSU;
            else
                result = CLOUD_VIA_CN;
        } else if (policy.equals("WMA")) {
            double[] scores = new double[3]; // RSU, Cloud via RSU, Cloud via CN
            scores[0] = statisticLogger.getFailureRate(EDGE_RSU);
            scores[1] = statisticLogger.getFailureRate(CLOUD_VIA_RSU);
            scores[2] = statisticLogger.getFailureRate(CLOUD_VIA_CN);

            if (scores[0] <= scores[1] && scores[0] <= scores[2])
                result = EDGE_RSU;
            else if (scores[1] <= scores[0] && scores[1] <= scores[2])
                result = CLOUD_VIA_RSU;
            else
                result = CLOUD_VIA_CN;
        } else if (policy.equals("MAB")) {
            double taskLength = task.getCloudletLength();
            int candidate = mabHelper.runUCB(taskLength);
            result = candidate + 1; // Maps {0,1,2} -> {EDGE_RSU, CLOUD_VIA_RSU, CLOUD_VIA_CN}
        } else if (policy.equals("GAME_THEORY")) {
            double wlanDelay = SimManager.getInstance().getNetworkModel()
                    .getUploadDelay(task.getMobileDeviceId(), EDGE_DATACENTER_ID, task);
            double wanDelay = SimManager.getInstance().getNetworkModel()
                    .getUploadDelay(task.getMobileDeviceId(), CLOUD_DATACENTER_VIA_CN, task);

            if (wlanDelay <= 0 || !Double.isFinite(wlanDelay)) {
                result = CLOUD_VIA_CN;
            } else if (wanDelay <= 0 || !Double.isFinite(wanDelay)) {
                result = EDGE_RSU;
            } else {
                double maxDelay = SimSettings.getInstance().getTaskLookUpTable()[task.getTaskType()][13];
                if (maxDelay <= 0 || !Double.isFinite(maxDelay)) {
                    maxDelay = Math.max(wlanDelay, wanDelay) * 2.0;
                }

                double prob = getGameTheoryHelper().getPi(task.getMobileDeviceId(), task.getCloudletLength(),
                        wlanDelay, wanDelay, maxDelay);
                if (SimUtils.getRandomDoubleNumber(0, 1) < prob)
                    result = EDGE_RSU;
                else
                    result = CLOUD_VIA_CN;
            }
        } else {
            SimLogger.printLine("Unknown simulation policy: " + policy + "! Terminating simulation...");
            System.exit(1);
        }

        // Map decision to EdgeCloudSim Datacenter ID
        switch (result) {
            case LOCAL_OBU:
                return LOCAL_OBU_DATACENTER_ID;
            case EDGE_RSU:
                return EDGE_DATACENTER_ID;
            case CLOUD_VIA_RSU:
                return CLOUD_DATACENTER_VIA_RSU;
            case CLOUD_VIA_CN:
                return CLOUD_DATACENTER_VIA_CN;
            default:
                return EDGE_DATACENTER_ID;
        }
    }

    /**
     * Core Proposed Heuristic: Evaluates RSU dwell time, LLM inference latency,
     * OBU local capability, and V2R/V2I network congestion.
     */
    private int selectLlmMobilityAwareTarget(Task task) {
        int vehicleId = task.getMobileDeviceId();
        int taskType = task.getTaskType();

        // Look up task SLA parameters from applications.xml
        // Index 2: maxDelayRequirement (sec), Index 12: delaySensitivity
        double maxDelayReq = SimSettings.getInstance().getTaskLookUpTable()[taskType][2];
        double delaySensitivity = SimSettings.getInstance().getTaskLookUpTable()[taskType][12];
        double taskLengthMI = task.getCloudletLength();

        // 1. Estimate RSU Dwell Time (how long vehicle remains connected to current
        // RSU)
        double remainingDwellTimeSec = estimateRemainingRsuDwellTime(vehicleId);

        // 2. Estimate Local OBU Execution Time
        double obuExecTime = estimateLocalObuDelay(vehicleId, taskLengthMI);

        // 3. Estimate RSU Edge Execution + V2R WLAN Round-Trip Time
        double avgEdgeUtil = getAvgEdgeUtilization();
        int servingRsuId = task.getSubmittedLocation().getServingWlanId();
        double rsuMips = getRsuVmMips(servingRsuId);
        double rsuComputeTime = (taskLengthMI / Math.max(rsuMips, 1000.0)) * (1.0 + (avgEdgeUtil / 100.0));
        double wlanUpload = SimManager.getInstance().getNetworkModel()
                .getUploadDelay(vehicleId, EDGE_DATACENTER_ID, task);
        double wlanDownload = SimManager.getInstance().getNetworkModel()
                .getDownloadDelay(EDGE_DATACENTER_ID, vehicleId, task);
        double totalRsuTime = wlanUpload + rsuComputeTime + wlanDownload;

        // 4. Estimate Cloud via Cellular (V2I) Time (unaffected by short RSU handovers)
        double cnUpload = SimManager.getInstance().getNetworkModel()
                .getUploadDelay(vehicleId, CLOUD_DATACENTER_VIA_CN, task);
        double cnDownload = SimManager.getInstance().getNetworkModel()
                .getDownloadDelay(CLOUD_DATACENTER_VIA_CN, vehicleId, task);
        double cloudComputeTime = taskLengthMI / 150000.0; // Cloud VM capacity (~150 GIPS)
        double totalCloudCnTime = cnUpload + cloudComputeTime + cnDownload;

        // Decision Rule A: Safety/Time-Critical Lightweight Prompts -> Prefer Local OBU
        // if fast enough
        if (delaySensitivity >= 0.75 && obuExecTime <= maxDelayReq) {
            return LOCAL_OBU;
        }

        // Decision Rule B: Check if RSU Edge can finish BEFORE vehicle leaves RSU
        // coverage (with 15% safety margin)
        boolean safeFromHandoverDrop = (totalRsuTime * 1.15) < remainingDwellTimeSec;
        boolean rsuNotOverloaded = avgEdgeUtil < 80.0;

        if (safeFromHandoverDrop && rsuNotOverloaded && totalRsuTime <= maxDelayReq) {
            return EDGE_RSU;
        }

        // Decision Rule C: Heavy Multimodal/Reasoning LLM Tasks where RSU would drop
        // due to speed/load
        // Fallback to Local OBU if OBU beats Cloud Cellular and meets deadline,
        // otherwise Cloud via C-V2X
        if (obuExecTime < totalCloudCnTime && obuExecTime <= maxDelayReq) {
            return LOCAL_OBU;
        }

        return CLOUD_VIA_CN;
    }

    /**
     * Queries the MIPS capacity of a VM on the serving RSU host.
     */
    private double getRsuVmMips(int rsuHostId) {
        List<EdgeVM> vmArray = SimManager.getInstance().getEdgeServerManager().getVmList(rsuHostId);
        if (vmArray != null && !vmArray.isEmpty()) {
            return vmArray.get(0).getMips();
        }
        return 40000.0; // Fallback default RSU VM MIPS
    }

    /**
     * Estimates remaining time (in seconds) before the vehicle exits the current
     * RSU's coverage zone.
     */
    private double estimateRemainingRsuDwellTime(int vehicleId) {
        LlmMobilityModel mobility = (LlmMobilityModel) SimManager.getInstance().getMobilityModel();
        double xPos = mobility.getLocation(vehicleId).getXPos();
        double speedKmh = mobility.getSpeed(vehicleId);
        double speedMs = Math.max(speedKmh / 3.6, 1.0); // Convert km/h to m/s, guard div-by-zero

        double positionInRsuCell = xPos % RSU_COVERAGE_METERS;
        double remainingDistance = RSU_COVERAGE_METERS - positionInRsuCell;

        return remainingDistance / speedMs;
    }

    /**
     * Estimates execution delay on the vehicle's local On-Board Unit (OBU) VM.
     */
    private double estimateLocalObuDelay(int vehicleId, double taskLengthMI) {
        List<MobileVM> vmList = SimManager.getInstance().getMobileServerManager().getVmList(vehicleId);
        if (vmList == null || vmList.isEmpty()) {
            return Double.MAX_VALUE;
        }
        MobileVM obuVm = vmList.get(0);
        double currentUtil = obuVm.getCloudletScheduler().getTotalUtilizationOfCpu(CloudSim.clock());
        double availableMips = obuVm.getMips() * Math.max(1.0 - currentUtil, 0.1);
        return taskLengthMI / availableMips;
    }

    @Override
    public Vm getVmToOffload(Task task, int deviceId) {
        Vm selectedVM = null;

        if (deviceId == LOCAL_OBU_DATACENTER_ID) {
            List<MobileVM> vmArray = SimManager.getInstance().getMobileServerManager()
                    .getVmList(task.getMobileDeviceId());
            if (!vmArray.isEmpty()) {
                selectedVM = vmArray.get(0);
            }
        } else if (deviceId == EDGE_DATACENTER_ID) {
            // Select least-loaded VM on the RSU covering the vehicle's current location
            int relatedHostId = task.getSubmittedLocation().getServingWlanId();
            List<EdgeVM> vmArray = SimManager.getInstance().getEdgeServerManager().getVmList(relatedHostId);

            double leastLoadedCpu = Double.MAX_VALUE;
            for (EdgeVM vm : vmArray) {
                double util = vm.getCloudletScheduler().getTotalUtilizationOfCpu(CloudSim.clock());
                if (util < leastLoadedCpu) {
                    leastLoadedCpu = util;
                    selectedVM = vm;
                }
            }
        } else if (deviceId == CLOUD_DATACENTER_VIA_RSU || deviceId == CLOUD_DATACENTER_VIA_CN) {
            // Select least-loaded Cloud VM
            int numOfCloudHosts = SimSettings.getInstance().getNumOfCloudHost();
            double leastLoadedCpu = Double.MAX_VALUE;

            for (int hostIndex = 0; hostIndex < numOfCloudHosts; hostIndex++) {
                List<CloudVM> vmArray = SimManager.getInstance().getCloudServerManager().getVmList(hostIndex);
                for (CloudVM vm : vmArray) {
                    double util = vm.getCloudletScheduler().getTotalUtilizationOfCpu(CloudSim.clock());
                    if (util < leastLoadedCpu) {
                        leastLoadedCpu = util;
                        selectedVM = vm;
                    }
                }
            }
        }

        return selectedVM;
    }

    @Override
    public void startEntity() {
        // Nothing to do
    }

    @Override
    public void processEvent(SimEvent arg0) {
        // Nothing to do
    }

    @Override
    public void shutdownEntity() {
        // Nothing to do
    }

    public double getAvgEdgeUtilization() {
        double totalUtilization = 0;
        double vmCounter = 0;

        for (int hostIndex = 0; hostIndex < numberOfHost; hostIndex++) {
            List<EdgeVM> vmArray = SimManager.getInstance().getEdgeServerManager().getVmList(hostIndex);
            for (EdgeVM vm : vmArray) {
                totalUtilization += vm.getCloudletScheduler().getTotalUtilizationOfCpu(CloudSim.clock()) * 100;
                vmCounter++;
            }
        }
        return vmCounter > 0 ? totalUtilization / vmCounter : 0;
    }

    public void taskCompleted(Task task, double serviceTime) {
        if (policy.equals("WMA")) {
            statisticLogger.addSuccessStat(task, serviceTime);
        } else if (policy.equals("MAB")) {
            mabHelper.updateUCB(task, serviceTime);
        }
    }

    public void taskFailed(Task task) {
        if (policy.equals("WMA")) {
            statisticLogger.addFailStat(task);
        } else if (policy.equals("MAB")) {
            mabHelper.updateUCB(task, 0);
        }
    }

    public void openTrainerOutputFile() {
        trainerLogger.openTrainerOutputFile();
    }

    public void closeTrainerOutputFile() {
        trainerLogger.closeTrainerOutputFile();
    }
}