/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Edge Server Manager
 *
 * Description:  Manages RSU Edge Datacenters, Hosts, and VMs along the highway.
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
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import edu.boun.edgecloudsim.core.SimManager;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.edge_server.EdgeHost;
import edu.boun.edgecloudsim.edge_server.EdgeServerManager;
import edu.boun.edgecloudsim.edge_server.EdgeVM;
import edu.boun.edgecloudsim.edge_server.EdgeVmAllocationPolicy_Custom;
import edu.boun.edgecloudsim.utils.Location;

public class LlmEdgeServerManager extends EdgeServerManager {
    private int hostIdCounter = 0;

    public LlmEdgeServerManager() {
    }

    @Override
    public void initialize() {
    }

    @Override
    public VmAllocationPolicy getVmAllocationPolicy(List<? extends Host> hostList, int dataCenterIndex) {
        return new EdgeVmAllocationPolicy_Custom(hostList, dataCenterIndex);
    }

    @Override
    public void startDatacenters() throws Exception {
        Document doc = SimSettings.getInstance().getEdgeDevicesDocument();
        NodeList datacenterList = doc.getElementsByTagName("datacenter");
        for (int i = 0; i < datacenterList.getLength(); i++) {
            Node datacenterNode = datacenterList.item(i);
            Element datacenterElement = (Element) datacenterNode;
            localDatacenters.add(createDatacenter(i, datacenterElement));
        }
    }

    @Override
    public void terminateDatacenters() {
        for (Datacenter dc : localDatacenters) {
            dc.shutdownEntity();
        }
    }

    @Override
    public void createVmList(int brokerId) {
        int hostCounter = 0;
        int vmCounter = 0;

        Document doc = SimSettings.getInstance().getEdgeDevicesDocument();
        NodeList datacenterList = doc.getElementsByTagName("datacenter");
        for (int i = 0; i < datacenterList.getLength(); i++) {
            Element datacenterElement = (Element) datacenterList.item(i);
            NodeList hostNodeList = datacenterElement.getElementsByTagName("host");
            for (int j = 0; j < hostNodeList.getLength(); j++) {
                vmList.add(hostCounter, new ArrayList<EdgeVM>());

                Element hostElement = (Element) hostNodeList.item(j);
                NodeList vmNodeList = hostElement.getElementsByTagName("VM");
                for (int k = 0; k < vmNodeList.getLength(); k++) {
                    Element vmElement = (Element) vmNodeList.item(k);

                    String vmm = vmElement.getAttribute("vmm");
                    int numOfCores = Integer.parseInt(vmElement.getElementsByTagName("core").item(0).getTextContent());
                    double mips = Double.parseDouble(vmElement.getElementsByTagName("mips").item(0).getTextContent());
                    int ram = Integer.parseInt(vmElement.getElementsByTagName("ram").item(0).getTextContent());
                    long storage = Long.parseLong(vmElement.getElementsByTagName("storage").item(0).getTextContent());
                    long bandwidth = SimSettings.getInstance().getWlanBandwidth()
                            / (hostNodeList.getLength() + vmNodeList.getLength());

                    EdgeVM vm = new EdgeVM(vmCounter, brokerId, mips, numOfCores, ram, bandwidth, storage, vmm,
                            new CloudletSchedulerTimeShared());
                    vmList.get(hostCounter).add(vm);
                    vmCounter++;
                }
                hostCounter++;
            }
        }
    }

    @Override
    public double getAvgUtilization() {
        double totalUtilization = 0;
        double vmCounter = 0;

        for (int i = 0; i < localDatacenters.size(); i++) {
            List<? extends Host> list = localDatacenters.get(i).getHostList();
            for (int j = 0; j < list.size(); j++) {
                Host host = list.get(j);
                List<EdgeVM> vmArray = SimManager.getInstance().getEdgeServerManager().getVmList(host.getId());
                for (EdgeVM vm : vmArray) {
                    totalUtilization += vm.getCloudletScheduler().getTotalUtilizationOfCpu(
                            org.cloudbus.cloudsim.core.CloudSim.clock()) * 100;
                    vmCounter++;
                }
            }
        }
        return vmCounter > 0 ? totalUtilization / vmCounter : 0;
    }

    private Datacenter createDatacenter(int index, Element datacenterElement) throws Exception {
        String arch = datacenterElement.getAttribute("arch");
        String os = datacenterElement.getAttribute("os");
        String vmm = datacenterElement.getAttribute("vmm");
        double costPerBw = Double
                .parseDouble(datacenterElement.getElementsByTagName("costPerBw").item(0).getTextContent());
        double costPerSec = Double
                .parseDouble(datacenterElement.getElementsByTagName("costPerSec").item(0).getTextContent());
        double costPerMem = Double
                .parseDouble(datacenterElement.getElementsByTagName("costPerMem").item(0).getTextContent());
        double costPerStorage = Double
                .parseDouble(datacenterElement.getElementsByTagName("costPerStorage").item(0).getTextContent());

        List<EdgeHost> hostList = createHosts(datacenterElement);

        String name = "EdgeDatacenter_" + Integer.toString(index);
        double timeZone = 3.0;
        LinkedList<Storage> storageList = new LinkedList<Storage>();

        DatacenterCharacteristics characteristics = new DatacenterCharacteristics(arch, os, vmm, hostList, timeZone,
                costPerSec, costPerMem, costPerStorage, costPerBw);

        VmAllocationPolicy vmPolicy = getVmAllocationPolicy(hostList, index);
        return new Datacenter(name, characteristics, vmPolicy, storageList, 0);
    }

    private List<EdgeHost> createHosts(Element datacenterElement) {
        List<EdgeHost> hostList = new ArrayList<EdgeHost>();

        Element location = (Element) datacenterElement.getElementsByTagName("location").item(0);
        String attractiveness = location.getElementsByTagName("attractiveness").item(0).getTextContent();
        int wlanId = Integer.parseInt(location.getElementsByTagName("wlan_id").item(0).getTextContent());
        int xPos = Integer.parseInt(location.getElementsByTagName("x_pos").item(0).getTextContent());
        int yPos = Integer.parseInt(location.getElementsByTagName("y_pos").item(0).getTextContent());
        int placeTypeIndex = Integer.parseInt(attractiveness);

        NodeList hostNodeList = datacenterElement.getElementsByTagName("host");
        for (int j = 0; j < hostNodeList.getLength(); j++) {
            Element hostElement = (Element) hostNodeList.item(j);
            int numOfCores = Integer.parseInt(hostElement.getElementsByTagName("core").item(0).getTextContent());
            double mips = Double.parseDouble(hostElement.getElementsByTagName("mips").item(0).getTextContent());
            int ram = Integer.parseInt(hostElement.getElementsByTagName("ram").item(0).getTextContent());
            long storage = Long.parseLong(hostElement.getElementsByTagName("storage").item(0).getTextContent());
            long bandwidth = SimSettings.getInstance().getWlanBandwidth() / hostNodeList.getLength();

            List<Pe> peList = new ArrayList<Pe>();
            for (int i = 0; i < numOfCores; i++) {
                peList.add(new Pe(i, new PeProvisionerSimple(mips)));
            }

            EdgeHost host = new EdgeHost(hostIdCounter, new RamProvisionerSimple(ram),
                    new BwProvisionerSimple(bandwidth), storage, peList, new VmSchedulerSpaceShared(peList));
            host.setPlace(new Location(placeTypeIndex, wlanId, xPos, yPos));
            hostList.add(host);
            hostIdCounter++;
        }
        return hostList;
    }
}