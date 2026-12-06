/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Mobile Device Manager
 *
 * Description:  Manages task offloading lifecycle across Local OBU, RSU Edge,
 *               Cloud via RSU, and Cloud via Cellular Network (CN).
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import org.cloudbus.cloudsim.UtilizationModel;
import org.cloudbus.cloudsim.UtilizationModelFull;
import org.cloudbus.cloudsim.Vm;
import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.core.CloudSimTags;
import org.cloudbus.cloudsim.core.SimEvent;

import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.core.SimSettings.NETWORK_DELAY_TYPES;
import edu.boun.edgecloudsim.edge_client.CpuUtilizationModel_Custom;
import edu.boun.edgecloudsim.edge_client.MobileDeviceManager;
import edu.boun.edgecloudsim.edge_client.Task;
import edu.boun.edgecloudsim.network.NetworkModel;
import edu.boun.edgecloudsim.utils.Location;
import edu.boun.edgecloudsim.utils.SimLogger;
import edu.boun.edgecloudsim.utils.TaskProperty;

public class LlmMobileDeviceManager extends MobileDeviceManager {
    private static final int BASE = 100000;
    private static final int REQUEST_RECEIVED_BY_CLOUD = BASE + 1;
    private static final int REQUEST_RECEIVED_BY_EDGE_DEVICE = BASE + 2;
    private static final int REQUEST_RECEIVED_BY_REMOTE_EDGE_DEVICE = BASE + 3;
    private static final int REQUEST_RECEIVED_BY_MOBILE_DEVICE = BASE + 4;
    private static final int RESPONSE_RECEIVED_BY_MOBILE_DEVICE = BASE + 5;

    private int taskIdCounter = 0;

    public LlmMobileDeviceManager() throws Exception {
    }

    @Override
    public void initialize() {
    }

    @Override
    public UtilizationModel getCpuUtilizationModel() {
        return new CpuUtilizationModel_Custom();
    }

    @Override
    public void startEntity() {
        super.startEntity();
    }

    @Override
    protected void processOtherEvent(SimEvent ev) {
        if (ev == null) {
            SimLogger.printLine(getName() + ".processOtherEvent(): Error - an event is null!");
            return;
        }

        NetworkModel networkModel = SimManager.getInstance().getNetworkModel();

        switch (ev.getTag()) {
            case REQUEST_RECEIVED_BY_MOBILE_DEVICE: {
                Task task = (Task) ev.getData();
                submitTaskToVm(task, SimSettings.VM_TYPES.MOBILE_VM);
                break;
            }
            case REQUEST_RECEIVED_BY_EDGE_DEVICE: {
                Task task = (Task) ev.getData();
                networkModel.uploadFinished(task.getSubmittedLocation(), SimSettings.GENERIC_EDGE_DEVICE_ID);
                submitTaskToVm(task, SimSettings.VM_TYPES.EDGE_VM);
                break;
            }
            case REQUEST_RECEIVED_BY_REMOTE_EDGE_DEVICE: {
                Task task = (Task) ev.getData();
                networkModel.uploadFinished(task.getSubmittedLocation(), SimSettings.GENERIC_EDGE_DEVICE_ID + 1);
                submitTaskToVm(task, SimSettings.VM_TYPES.EDGE_VM);
                break;
            }
            case REQUEST_RECEIVED_BY_CLOUD: {
                Task task = (Task) ev.getData();
                networkModel.uploadFinished(task.getSubmittedLocation(), SimSettings.CLOUD_DATACENTER_ID);
                submitTaskToVm(task, SimSettings.VM_TYPES.CLOUD_VM);
                break;
            }
            case RESPONSE_RECEIVED_BY_MOBILE_DEVICE: {
                Task task = (Task) ev.getData();
                int dcId = task.getAssociatedDatacenterId();

                if (dcId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
                    networkModel.downloadFinished(task.getSubmittedLocation(), LlmNetworkModel.GSM_DATACENTER_ID);
                } else if (dcId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_RSU) {
                    networkModel.downloadFinished(task.getSubmittedLocation(), SimSettings.CLOUD_DATACENTER_ID);
                } else if (dcId == LlmEdgeOrchestrator.EDGE_DATACENTER_ID) {
                    networkModel.downloadFinished(task.getSubmittedLocation(), SimSettings.GENERIC_EDGE_DEVICE_ID);
                }

                double serviceTime = CloudSim.clock() - task.getCreationTime();
                SimLogger.getInstance().taskEnded(task.getCloudletId(), CloudSim.clock());
                ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskCompleted(task, serviceTime);
                break;
            }
            default:
                SimLogger.printLine(getName() + ".processOtherEvent(): Unknown event tag: " + ev.getTag());
                break;
        }
    }

    @Override
    protected void processCloudletReturn(SimEvent ev) {
        NetworkModel networkModel = SimManager.getInstance().getNetworkModel();
        Task task = (Task) ev.getData();

        SimLogger.getInstance().taskExecuted(task.getCloudletId());
        int dcId = task.getAssociatedDatacenterId();

        // Case 1: Local OBU execution completed -> No wireless download needed
        if (dcId == LlmEdgeOrchestrator.LOCAL_OBU_DATACENTER_ID) {
            double serviceTime = CloudSim.clock() - task.getCreationTime();
            SimLogger.getInstance().taskEnded(task.getCloudletId(), CloudSim.clock());
            ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskCompleted(task, serviceTime);
            return;
        }

        // Case 2: Remote RSU or Cloud execution completed -> Download LLM response
        // tokens
        Location currentLocation = SimManager.getInstance().getMobilityModel()
                .getLocation(task.getMobileDeviceId(), CloudSim.clock());

        if (dcId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
            double cnDelay = networkModel.getDownloadDelay(LlmNetworkModel.GSM_DATACENTER_ID, task.getMobileDeviceId(),
                    task);
            if (cnDelay > 0) {
                networkModel.downloadStarted(currentLocation, LlmNetworkModel.GSM_DATACENTER_ID);
                SimLogger.getInstance().setDownloadDelay(task.getCloudletId(), cnDelay, NETWORK_DELAY_TYPES.GSM_DELAY);
                schedule(getId(), cnDelay, RESPONSE_RECEIVED_BY_MOBILE_DEVICE, task);
            } else {
                SimLogger.getInstance().failedDueToBandwidth(task.getCloudletId(), CloudSim.clock(),
                        NETWORK_DELAY_TYPES.GSM_DELAY);
                ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
            }
        } else if (dcId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_RSU) {
            // Verify vehicle is still within the same RSU coverage zone for V2R download
            if (task.getSubmittedLocation().getServingWlanId() == currentLocation.getServingWlanId()) {
                double wanDelay = networkModel.getDownloadDelay(SimSettings.CLOUD_DATACENTER_ID,
                        task.getMobileDeviceId(), task);
                if (wanDelay > 0) {
                    networkModel.downloadStarted(currentLocation, SimSettings.CLOUD_DATACENTER_ID);
                    SimLogger.getInstance().setDownloadDelay(task.getCloudletId(), wanDelay,
                            NETWORK_DELAY_TYPES.WAN_DELAY);
                    schedule(getId(), wanDelay, RESPONSE_RECEIVED_BY_MOBILE_DEVICE, task);
                } else {
                    SimLogger.getInstance().failedDueToBandwidth(task.getCloudletId(), CloudSim.clock(),
                            NETWORK_DELAY_TYPES.WAN_DELAY);
                    ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
                }
            } else {
                SimLogger.getInstance().failedDueToMobility(task.getCloudletId(), CloudSim.clock());
                ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
            }
        } else if (dcId == LlmEdgeOrchestrator.EDGE_DATACENTER_ID) {
            // Verify vehicle has not exited the RSU cell during LLM inference
            if (task.getSubmittedLocation().getServingWlanId() == currentLocation.getServingWlanId()) {
                double wlanDelay = networkModel.getDownloadDelay(SimSettings.GENERIC_EDGE_DEVICE_ID,
                        task.getMobileDeviceId(), task);
                if (wlanDelay > 0) {
                    networkModel.downloadStarted(currentLocation, SimSettings.GENERIC_EDGE_DEVICE_ID);
                    SimLogger.getInstance().setDownloadDelay(task.getCloudletId(), wlanDelay,
                            NETWORK_DELAY_TYPES.WLAN_DELAY);
                    schedule(getId(), wlanDelay, RESPONSE_RECEIVED_BY_MOBILE_DEVICE, task);
                } else {
                    SimLogger.getInstance().failedDueToBandwidth(task.getCloudletId(), CloudSim.clock(),
                            NETWORK_DELAY_TYPES.WLAN_DELAY);
                    ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
                }
            } else {
                // Mobility handover failure! Vehicle moved out of RSU range before response
                // returned
                SimLogger.getInstance().failedDueToMobility(task.getCloudletId(), CloudSim.clock());
                ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
            }
        }
    }

    @Override
    public void submitTask(TaskProperty edgeTask) {
        double delay = 0;
        int nextEvent = 0;
        int nextDeviceForNetworkModel = 0;
        NETWORK_DELAY_TYPES delayType = NETWORK_DELAY_TYPES.WLAN_DELAY;

        NetworkModel networkModel = SimManager.getInstance().getNetworkModel();
        Task task = createTask(edgeTask);

        Location currentLocation = SimManager.getInstance().getMobilityModel()
                .getLocation(task.getMobileDeviceId(), CloudSim.clock());
        task.setSubmittedLocation(currentLocation);

        SimLogger.getInstance().addLog(task.getMobileDeviceId(), task.getCloudletId(), task.getTaskType(),
                (int) task.getCloudletLength(), (int) task.getCloudletFileSize(), (int) task.getCloudletOutputSize());

        // Query LlmEdgeOrchestrator for offloading destination
        int nextHopId = SimManager.getInstance().getEdgeOrchestrator().getDeviceToOffload(task);
        task.setAssociatedDatacenterId(nextHopId);

        if (nextHopId == LlmEdgeOrchestrator.LOCAL_OBU_DATACENTER_ID) {
            delay = 0;
            nextEvent = REQUEST_RECEIVED_BY_MOBILE_DEVICE;
        } else if (nextHopId == LlmEdgeOrchestrator.EDGE_DATACENTER_ID) {
            delay = networkModel.getUploadDelay(task.getMobileDeviceId(), SimSettings.GENERIC_EDGE_DEVICE_ID, task);
            nextEvent = REQUEST_RECEIVED_BY_EDGE_DEVICE;
            nextDeviceForNetworkModel = SimSettings.GENERIC_EDGE_DEVICE_ID;
            delayType = NETWORK_DELAY_TYPES.WLAN_DELAY;
        } else if (nextHopId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_RSU) {
            delay = networkModel.getUploadDelay(task.getMobileDeviceId(), SimSettings.CLOUD_DATACENTER_ID, task);
            nextEvent = REQUEST_RECEIVED_BY_CLOUD;
            nextDeviceForNetworkModel = SimSettings.CLOUD_DATACENTER_ID;
            delayType = NETWORK_DELAY_TYPES.WAN_DELAY;
        } else if (nextHopId == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
            delay = networkModel.getUploadDelay(task.getMobileDeviceId(), LlmNetworkModel.GSM_DATACENTER_ID, task);
            nextEvent = REQUEST_RECEIVED_BY_CLOUD;
            nextDeviceForNetworkModel = LlmNetworkModel.GSM_DATACENTER_ID;
            delayType = NETWORK_DELAY_TYPES.GSM_DELAY;
        }

        if (delay >= 0) {
            Vm selectedVM = SimManager.getInstance().getEdgeOrchestrator().getVmToOffload(task, nextHopId);

            if (selectedVM != null) {
                task.setAssociatedHostId(selectedVM.getHost().getId());
                task.setAssociatedVmId(selectedVM.getId());
                getCloudletList().add(task);
                bindCloudletToVm(task.getCloudletId(), selectedVM.getId());

                if (nextHopId != LlmEdgeOrchestrator.LOCAL_OBU_DATACENTER_ID) {
                    networkModel.uploadStarted(currentLocation, nextDeviceForNetworkModel);
                    SimLogger.getInstance().setUploadDelay(task.getCloudletId(), delay, delayType);
                }

                SimLogger.getInstance().taskStarted(task.getCloudletId(), CloudSim.clock());
                schedule(getId(), delay, nextEvent, task);
            } else {
                SimLogger.getInstance().rejectedDueToVMCapacity(task.getCloudletId(), CloudSim.clock(),
                        SimSettings.VM_TYPES.EDGE_VM.ordinal());
                ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
            }
        } else {
            SimLogger.getInstance().rejectedDueToBandwidth(task.getCloudletId(), CloudSim.clock(),
                    SimSettings.VM_TYPES.EDGE_VM.ordinal(), delayType);
            ((LlmEdgeOrchestrator) SimManager.getInstance().getEdgeOrchestrator()).taskFailed(task);
        }
    }

    private void submitTaskToVm(Task task, SimSettings.VM_TYPES vmType) {
        schedule(getVmsToDatacentersMap().get(task.getVmId()), 0, CloudSimTags.CLOUDLET_SUBMIT, task);
        SimLogger.getInstance().taskAssigned(task.getCloudletId(), task.getAssociatedDatacenterId(),
                task.getAssociatedHostId(), task.getAssociatedVmId(), vmType.ordinal());
    }

    private Task createTask(TaskProperty edgeTask) {
        UtilizationModel utilizationModel = new UtilizationModelFull();
        UtilizationModel utilizationModelCPU = getCpuUtilizationModel();

        Task task = new Task(edgeTask.getMobileDeviceId(), ++taskIdCounter,
                edgeTask.getLength(), edgeTask.getPesNumber(),
                edgeTask.getInputFileSize(), edgeTask.getOutputFileSize(),
                utilizationModelCPU, utilizationModel, utilizationModel);

        task.setUserId(getId());
        task.setTaskType(edgeTask.getTaskType());

        if (utilizationModelCPU instanceof CpuUtilizationModel_Custom) {
            ((CpuUtilizationModel_Custom) utilizationModelCPU).setTask(task);
        }

        return task;
    }
}