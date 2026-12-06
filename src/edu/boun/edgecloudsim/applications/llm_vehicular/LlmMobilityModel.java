/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Title:        EdgeCloudSim - LLM Vehicular Mobility Model
 *
 * Description:  Models circular highway vehicular movement across 40 RSUs
 *               with dynamic segment speeds and exposes velocity for dwell-time estimation.
 *
 * Licence:      GPL - http://www.gnu.org/copyleft/gpl.html
 */

package edu.boun.edgecloudsim.applications.llm_vehicular;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.Map.Entry;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.mobility.MobilityModel;
import edu.boun.edgecloudsim.utils.Location;
import edu.boun.edgecloudsim.utils.SimLogger;
import edu.boun.edgecloudsim.utils.SimUtils;

public class LlmMobilityModel extends MobilityModel {
    private List<TreeMap<Double, Location>> treeMapArray;
    private double[] currentSpeeds; // Tracks latest speed (km/h) per vehicle
    private int[] placeTypeIndices;

    public LlmMobilityModel(int _numberOfMobileDevices, double _simulationTime) {
        super(_numberOfMobileDevices, _simulationTime);
    }

    @Override
    public void initialize() {
        treeMapArray = new ArrayList<TreeMap<Double, Location>>();
        currentSpeeds = new double[numberOfMobileDevices];

        int numOfRSUs = SimSettings.getInstance().getNumOfEdgeDatacenters(); // 40 RSUs
        placeTypeIndices = new int[numOfRSUs];

        // Parse attractiveness / placeTypeIndex from edge_devices.xml
        Document doc = SimSettings.getInstance().getEdgeDevicesDocument();
        NodeList datacenterList = doc.getElementsByTagName("datacenter");
        for (int i = 0; i < numOfRSUs; i++) {
            if (i < datacenterList.getLength()) {
                Element dcElement = (Element) datacenterList.item(i);
                Element location = (Element) dcElement.getElementsByTagName("location").item(0);
                placeTypeIndices[i] = Integer
                        .parseInt(location.getElementsByTagName("attractiveness").item(0).getTextContent());
            } else {
                placeTypeIndices[i] = 0;
            }
        }

        double rsuCoverage = 400.0; // 400 meters per RSU -> 16,000 meters total highway

        // Generate trajectory for each vehicle
        for (int i = 0; i < numberOfMobileDevices; i++) {
            TreeMap<Double, Location> treeMap = new TreeMap<Double, Location>();

            // Random initial RSU placement along the 16 km road
            int initialRsuId = SimUtils.getRandomNumber(0, numOfRSUs - 1);
            double initialX = (initialRsuId * rsuCoverage) + SimUtils.getRandomDoubleNumber(0, rsuCoverage - 1);
            int placeTypeIndex = placeTypeIndices[initialRsuId];

            double initialSpeed = getSegmentSpeedKmh(initialRsuId);
            currentSpeeds[i] = initialSpeed;

            treeMap.put(SimSettings.CLIENT_ACTIVITY_START_TIME,
                    new Location(placeTypeIndex, initialRsuId, (int) initialX, 0));

            double currentTime = SimSettings.CLIENT_ACTIVITY_START_TIME;
            double currentX = initialX;
            int currentRsuId = initialRsuId;

            while (currentTime < simulationTime) {
                double speedKmh = getSegmentSpeedKmh(currentRsuId);
                double speedMs = speedKmh / 3.6;

                // Time required to traverse the remaining distance in current RSU zone
                double distanceToNextRsu = rsuCoverage - (currentX % rsuCoverage);
                double travelTime = distanceToNextRsu / speedMs;

                currentTime += travelTime;
                currentX = (currentX + distanceToNextRsu) % (numOfRSUs * rsuCoverage);
                currentRsuId = (int) (currentX / rsuCoverage);
                int nextPlaceType = placeTypeIndices[currentRsuId];

                treeMap.put(currentTime, new Location(nextPlaceType, currentRsuId, (int) currentX, 0));
            }

            treeMapArray.add(treeMap);
        }
    }

    @Override
    public Location getLocation(int deviceId, double time) {
        TreeMap<Double, Location> treeMap = treeMapArray.get(deviceId);
        Entry<Double, Location> e = treeMap.floorEntry(time);

        if (e == null) {
            SimLogger.printLine(
                    "Impossible has occurred! No location found for vehicle " + deviceId + " at time " + time);
            System.exit(1);
        }

        Location baseLoc = e.getValue();
        double elapsedTime = time - e.getKey();
        int rsuId = baseLoc.getServingWlanId();
        double speedKmh = getSegmentSpeedKmh(rsuId);
        currentSpeeds[deviceId] = speedKmh;

        double totalRoadLength = SimSettings.getInstance().getNumOfEdgeDatacenters() * 400.0;
        double interpolatedX = (baseLoc.getXPos() + (elapsedTime * (speedKmh / 3.6))) % totalRoadLength;
        int currentRsuId = (int) (interpolatedX / 400.0);

        return new Location(baseLoc.getPlaceTypeIndex(), currentRsuId, (int) interpolatedX, 0);
    }

    /**
     * Convenience overload used by LlmEdgeOrchestrator at current simulation clock.
     */
    public Location getLocation(int deviceId) {
        return getLocation(deviceId, org.cloudbus.cloudsim.core.CloudSim.clock());
    }

    /**
     * Returns current vehicle velocity in km/h for RSU dwell-time calculation.
     */
    public double getSpeed(int deviceId) {
        return currentSpeeds[deviceId];
    }

    /**
     * Maps road segment (RSU index) to highway speed profile (20, 40, or 60 km/h)
     * matching the congestion zones in sample_app5.
     */
    private double getSegmentSpeedKmh(int rsuId) {
        if (rsuId == 10 || rsuId == 11 || rsuId == 30 || rsuId == 31) {
            return 20.0; // Congested bottleneck segment
        } else if ((rsuId >= 6 && rsuId <= 15) || (rsuId >= 26 && rsuId <= 35)) {
            return 40.0; // Moderate traffic segment
        }
        return 60.0; // Free-flow highway segment
    }
}