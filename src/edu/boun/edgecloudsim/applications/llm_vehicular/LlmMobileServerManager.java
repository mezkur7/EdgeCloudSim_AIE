/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Mobile Server Manager
 *
 * Description:  Provisions local On-Board Unit (OBU) compute resources inside each vehicle
 *               to support local Small Language Model (SLM) inference.
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import org.cloudbus.cloudsim.CloudletSchedulerTimeShared;
import org.cloudbus.cloudsim.Datacenter;
import org.cloudbus.cloudsim.DatacenterCharacteristics;
import org.cloudbus.cloudsim.Host;
import org.cloudbus.cloudsim.Pe;
import org.cloudbus.cloudsim.Storage;
import org.cloudbus.cloudsim.VmAllocationPolicy;
import org.cloudbus.cloudsim.VmSchedulerSpaceShared;
import org.cloudbus.cloudsim.provisioners.BwProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.PeProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.RamProvisionerSimple;

import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileHost;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileServerManager;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileVM;
import edu.boun.edgecloudsim.edge_client.mobile_processing_unit.MobileVmAllocationPolicy_Custom;

public class LlmMobileServerManager extends MobileServerManager {
    private int numOfMobileDevices = 0;

    public LlmMobileServerManager(int _numOfMobileDevices) {
        this.numOfMobileDevices = _numOfMobileDevices;
    }

    @Override
    public void initialize() {
        // Nothing extra required at init
    }

    @Override
    public VmAllocationPolicy getVmAllocationPolicy(List<? extends Host> list, int dataCenterIndex) {
        return new MobileVmAllocationPolicy_Custom(list, dataCenterIndex);
    }

    @Override
    public void startDatacenters() throws Exception {
        localDatacenter = createDatacenter(SimSettings.MOBILE_DATACENTER_ID);
    }

    @Override
    public void terminateDatacenters() {
        localDatacenter.shutdownEntity();
    }

    @Override
    public void createVmList(int brokerId) {
        int vmCounter = SimSettings.getInstance().getNumOfEdgeVMs()
                + SimSettings.getInstance().getNumOfCloudVMs();

        for (int i = 0; i < numOfMobileDevices; i++) {
            vmList.add(i, new ArrayList<MobileVM>());

            String vmm = "Xen";
            int numOfCores = SimSettings.getInstance().getCoreForMobileVM();
            double mips = SimSettings.getInstance().getMipsForMobileVM();
            int ram = SimSettings.getInstance().getRamForMobileVM();
            long storage = SimSettings.getInstance().getStorageForMobileVM();
            long bandwidth = 0;

            // Provision 1 OBU VM per vehicle
            MobileVM vm = new MobileVM(vmCounter, brokerId, mips, numOfCores, ram, bandwidth, storage, vmm,
                    new CloudletSchedulerTimeShared());
            vmList.get(i).add(vm);
            vmCounter++;
        }
    }

    @Override
    public double getAvgUtilization() {
        double totalUtilization = 0;
        double vmCounter = 0;

        List<? extends Host> list = localDatacenter.getHostList();
        for (int i = 0; i < list.size(); i++) {
            MobileHost host = (MobileHost) list.get(i);
            List<MobileVM> vmArray = SimManager.getInstance().getMobileServerManager()
                    .getVmList(host.getMobileDeviceId());
            for (MobileVM vm : vmArray) {
                totalUtilization += vm.getCloudletScheduler().getTotalUtilizationOfCpu(
                        org.cloudbus.cloudsim.core.CloudSim.clock()) * 100;
                vmCounter++;
            }
        }
        return vmCounter > 0 ? totalUtilization / vmCounter : 0;
    }

    private Datacenter createDatacenter(int index) throws Exception {
        String arch = "x86";
        String os = "Linux";
        String vmm = "Xen";
        double costPerBw = 0;
        double costPerSec = 0;
        double costPerMem = 0;
        double costPerStorage = 0;

        List<MobileHost> hostList = createHosts();

        String name = "MobileDatacenter_" + Integer.toString(index);
        double timeZone = 3.0;
        LinkedList<Storage> storageList = new LinkedList<Storage>();

        DatacenterCharacteristics characteristics = new DatacenterCharacteristics(arch, os, vmm, hostList, timeZone,
                costPerSec, costPerMem, costPerStorage, costPerBw);

        VmAllocationPolicy vmPolicy = getVmAllocationPolicy(hostList, index);
        return new Datacenter(name, characteristics, vmPolicy, storageList, 0);
    }

    private List<MobileHost> createHosts() {
        List<MobileHost> hostList = new ArrayList<MobileHost>();

        for (int i = 0; i < numOfMobileDevices; i++) {
            int numOfCores = SimSettings.getInstance().getCoreForMobileVM();
            double mips = SimSettings.getInstance().getMipsForMobileVM();
            int ram = SimSettings.getInstance().getRamForMobileVM();
            long storage = SimSettings.getInstance().getStorageForMobileVM();
            long bandwidth = 0;

            List<Pe> peList = new ArrayList<Pe>();
            for (int j = 0; j < numOfCores; j++) {
                peList.add(new Pe(j, new PeProvisionerSimple(mips)));
            }

            MobileHost host = new MobileHost(i, new RamProvisionerSimple(ram), new BwProvisionerSimple(bandwidth),
                    storage, peList, new VmSchedulerSpaceShared(peList));
            host.setMobileDeviceId(i);
            hostList.add(host);
        }
        return hostList;
    }
}