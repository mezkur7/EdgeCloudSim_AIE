/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Network Model
 *
 * Description:  MMPP/M/1 queueing network model for V2R (WLAN/RSU), MAN,
 *               WAN (fiber), and V2I (Cellular C-V2X) links.
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import org.cloudbus.cloudsim.core.CloudSim;

import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.edge_client.Task;
import edu.boun.edgecloudsim.network.NetworkModel;
import edu.boun.edgecloudsim.utils.Location;

public class LlmNetworkModel extends NetworkModel {
    public static final int GSM_DATACENTER_ID = 3;
    public static final double MAX_WLAN_DELAY = 1.5;
    public static final double MAX_WAN_DELAY = 2.5;
    public static final double MAX_GSM_DELAY = 3.0;

    private int[] wlanClients;
    private int wanClients;
    private int gsmClients;

    private double lastPoissonMeanUpdateTime;
    private double avgWlanTaskInputSize;
    private double avgWlanTaskOutputSize;
    private double avgWanTaskInputSize;
    private double avgWanTaskOutputSize;
    private double avgGsmTaskInputSize;
    private double avgGsmTaskOutputSize;

    private double wlanPoissonMean;
    private double wanPoissonMean;
    private double gsmPoissonMean;

    public LlmNetworkModel(int _numberOfMobileDevices, String _simScenario) {
        super(_numberOfMobileDevices, _simScenario);
    }

    @Override
    public void initialize() {
        int numOfAccessPoints = SimSettings.getInstance().getNumOfEdgeDatacenters();
        wlanClients = new int[numOfAccessPoints];
        wanClients = 0;
        gsmClients = 0;
        lastPoissonMeanUpdateTime = 0;

        // Compute baseline task sizes and arrival rates from applications.xml
        double[][] taskLookUpTable = SimSettings.getInstance().getTaskLookUpTable();
        double totalProb = 0;
        double weightedInput = 0;
        double weightedOutput = 0;
        double weightedInterarrival = 0;

        for (int i = 0; i < taskLookUpTable.length; i++) {
            double prob = taskLookUpTable[i][0] / 100.0;
            totalProb += prob;
            weightedInterarrival += prob * taskLookUpTable[i][1];
            weightedInput += prob * taskLookUpTable[i][5];
            weightedOutput += prob * taskLookUpTable[i][6];
        }

        avgWlanTaskInputSize = weightedInput;
        avgWlanTaskOutputSize = weightedOutput;
        avgWanTaskInputSize = weightedInput;
        avgWanTaskOutputSize = weightedOutput;
        avgGsmTaskInputSize = weightedInput;
        avgGsmTaskOutputSize = weightedOutput;

        double baseArrivalRate = (totalProb > 0 && weightedInterarrival > 0) ? (1.0 / weightedInterarrival) : 0.2;
        wlanPoissonMean = baseArrivalRate * (numberOfMobileDevices / (double) Math.max(numOfAccessPoints, 1));
        wanPoissonMean = baseArrivalRate * numberOfMobileDevices * 0.25;
        gsmPoissonMean = baseArrivalRate * numberOfMobileDevices * 0.25;
    }

    @Override
    public double getUploadDelay(int sourceDeviceId, int destDeviceId, Task task) {
        Location accessPointLocation = SimManager.getInstance().getMobilityModel()
                .getLocation(sourceDeviceId, CloudSim.clock());

        if (destDeviceId == SimSettings.GENERIC_EDGE_DEVICE_ID) {
            return getWlanUploadDelay(accessPointLocation, task.getCloudletFileSize());
        } else if (destDeviceId == SimSettings.CLOUD_DATACENTER_ID) {
            double wlanDelay = getWlanUploadDelay(accessPointLocation, task.getCloudletFileSize());
            double wanDelay = getWanUploadDelay(task.getCloudletFileSize());
            if (wlanDelay < 0 || wanDelay < 0)
                return -1;
            return wlanDelay + wanDelay;
        } else if (destDeviceId == GSM_DATACENTER_ID || destDeviceId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
            return getGsmUploadDelay(task.getCloudletFileSize());
        }
        return 0;
    }

    @Override
    public double getDownloadDelay(int sourceDeviceId, int destDeviceId, Task task) {
        Location accessPointLocation = SimManager.getInstance().getMobilityModel()
                .getLocation(destDeviceId, CloudSim.clock());

        if (sourceDeviceId == SimSettings.GENERIC_EDGE_DEVICE_ID) {
            return getWlanDownloadDelay(accessPointLocation, task.getCloudletOutputSize());
        } else if (sourceDeviceId == SimSettings.CLOUD_DATACENTER_ID) {
            double wlanDelay = getWlanDownloadDelay(accessPointLocation, task.getCloudletOutputSize());
            double wanDelay = getWanDownloadDelay(task.getCloudletOutputSize());
            if (wlanDelay < 0 || wanDelay < 0)
                return -1;
            return wlanDelay + wanDelay;
        } else if (sourceDeviceId == GSM_DATACENTER_ID
                || sourceDeviceId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
            return getGsmDownloadDelay(task.getCloudletOutputSize());
        }
        return 0;
    }

    @Override
    public void uploadStarted(Location accessPointLocation, int destDeviceId) {
        if (destDeviceId == SimSettings.GENERIC_EDGE_DEVICE_ID) {
            wlanClients[accessPointLocation.getServingWlanId()]++;
        } else if (destDeviceId == SimSettings.CLOUD_DATACENTER_ID) {
            wlanClients[accessPointLocation.getServingWlanId()]++;
            wanClients++;
        } else if (destDeviceId == GSM_DATACENTER_ID) {
            gsmClients++;
        }
    }

    @Override
    public void uploadFinished(Location accessPointLocation, int destDeviceId) {
        if (destDeviceId == SimSettings.GENERIC_EDGE_DEVICE_ID) {
            wlanClients[accessPointLocation.getServingWlanId()] = Math.max(0,
                    wlanClients[accessPointLocation.getServingWlanId()] - 1);
        } else if (destDeviceId == SimSettings.CLOUD_DATACENTER_ID) {
            wlanClients[accessPointLocation.getServingWlanId()] = Math.max(0,
                    wlanClients[accessPointLocation.getServingWlanId()] - 1);
            wanClients = Math.max(0, wanClients - 1);
        } else if (destDeviceId == GSM_DATACENTER_ID) {
            gsmClients = Math.max(0, gsmClients - 1);
        }
    }

    @Override
    public void downloadStarted(Location accessPointLocation, int sourceDeviceId) {
        uploadStarted(accessPointLocation, sourceDeviceId);
    }

    @Override
    public void downloadFinished(Location accessPointLocation, int sourceDeviceId) {
        uploadFinished(accessPointLocation, sourceDeviceId);
    }

    private double getWlanUploadDelay(Location loc, double dataSizeKB) {
        return calculateMmppM1Delay(SimSettings.getInstance().getWlanBandwidth(), dataSizeKB,
                wlanClients[loc.getServingWlanId()], wlanPoissonMean, avgWlanTaskInputSize, MAX_WLAN_DELAY);
    }

    private double getWlanDownloadDelay(Location loc, double dataSizeKB) {
        return calculateMmppM1Delay(SimSettings.getInstance().getWlanBandwidth(), dataSizeKB,
                wlanClients[loc.getServingWlanId()], wlanPoissonMean, avgWlanTaskOutputSize, MAX_WLAN_DELAY);
    }

    private double getWanUploadDelay(double dataSizeKB) {
        double delay = calculateMmppM1Delay(SimSettings.getInstance().getWanBandwidth(), dataSizeKB,
                wanClients, wanPoissonMean, avgWanTaskInputSize, MAX_WAN_DELAY);
        return delay < 0 ? -1 : delay + SimSettings.getInstance().getWanPropagationDelay();
    }

    private double getWanDownloadDelay(double dataSizeKB) {
        double delay = calculateMmppM1Delay(SimSettings.getInstance().getWanBandwidth(), dataSizeKB,
                wanClients, wanPoissonMean, avgWanTaskOutputSize, MAX_WAN_DELAY);
        return delay < 0 ? -1 : delay + SimSettings.getInstance().getWanPropagationDelay();
    }

    private double getGsmUploadDelay(double dataSizeKB) {
        double delay = calculateMmppM1Delay(SimSettings.getInstance().getGsmBandwidth(), dataSizeKB,
                gsmClients, gsmPoissonMean, avgGsmTaskInputSize, MAX_GSM_DELAY);
        return delay < 0 ? -1 : delay + SimSettings.getInstance().getGsmPropagationDelay();
    }

    private double getGsmDownloadDelay(double dataSizeKB) {
        double delay = calculateMmppM1Delay(SimSettings.getInstance().getGsmBandwidth(), dataSizeKB,
                gsmClients, gsmPoissonMean, avgGsmTaskOutputSize, MAX_GSM_DELAY);
        return delay < 0 ? -1 : delay + SimSettings.getInstance().getGsmPropagationDelay();
    }

    /**
     * Computes M/M/1 queueing + transmission delay in seconds.
     * Returns -1 if channel utilization exceeds capacity or delay exceeds
     * threshold.
     */
    private double calculateMmppM1Delay(double bandwidthKbps, double dataSizeKB, int activeClients,
            double arrivalRate, double avgPacketSizeKB, double maxDelayThreshold) {
        double dataBits = dataSizeKB * 8.0 * 1024.0;
        double bwBps = Math.max(bandwidthKbps * 1000.0, 1.0);
        double serviceRate = bwBps / Math.max(avgPacketSizeKB * 8.0 * 1024.0, 1.0);
        double effectiveArrival = arrivalRate * Math.max(activeClients, 1);

        if (effectiveArrival >= serviceRate * 0.95) {
            return -1; // Link congested / dropped
        }

        double txTime = dataBits / bwBps;
        double queueTime = 1.0 / (serviceRate - effectiveArrival);
        double totalDelay = txTime + (queueTime * 0.1);

        return totalDelay > maxDelayThreshold ? -1 : totalDelay;
    }
}