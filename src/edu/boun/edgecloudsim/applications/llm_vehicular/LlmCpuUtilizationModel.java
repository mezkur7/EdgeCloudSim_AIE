/* SPDX-License-Identifier: GPL-3.0-or-later */
package edu.boun.edgecloudsim.applications.llm_vehicular;

import org.cloudbus.cloudsim.UtilizationModel;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.edge_client.Task;

public class LlmCpuUtilizationModel implements UtilizationModel {
    private Task task;

    public LlmCpuUtilizationModel() {
    }

    @Override
    public double getUtilization(double time) {
        int index = 9; // Default Edge VM utilization column in applications.xml
        if (task.getAssociatedDatacenterId() == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_RSU
                || task.getAssociatedDatacenterId() == LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN) {
            index = 10; // Cloud VM utilization column
        } else if (task.getAssociatedDatacenterId() == LlmEdgeOrchestrator.LOCAL_OBU_DATACENTER_ID) {
            index = 11; // Mobile (OBU) VM utilization column
        }
        return SimSettings.getInstance().getTaskLookUpTable()[task.getTaskType()][index] / 100.0;
    }

    public void setTask(Task _task) {
        task = _task;
    }
}