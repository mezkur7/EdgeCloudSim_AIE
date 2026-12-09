/* SPDX-License-Identifier: GPL-3.0-or-later */
package edu.boun.edgecloudsim.applications.llm_vehicular;

import java.util.ArrayList;
import org.apache.commons.math3.distribution.ExponentialDistribution;
import edu.boun.edgecloudsim.core.SimSettings;
import edu.boun.edgecloudsim.task_generator.LoadGeneratorModel;
import edu.boun.edgecloudsim.utils.SimLogger;
import edu.boun.edgecloudsim.utils.SimUtils;
import edu.boun.edgecloudsim.utils.TaskProperty;

public class LlmLoadGenerator extends LoadGeneratorModel {
    private int[] taskTypeOfDevices;

    public LlmLoadGenerator(int _numberOfMobileDevices, double _simulationTime, String _simScenario) {
        super(_numberOfMobileDevices, _simulationTime, _simScenario);
    }

    @Override
    public void initializeModel() {
        taskList = new ArrayList<TaskProperty>();
        double[][] taskLookUpTable = SimSettings.getInstance().getTaskLookUpTable();
        taskTypeOfDevices = new int[numberOfMobileDevices];

        ExponentialDistribution[] expRngList = new ExponentialDistribution[taskLookUpTable.length];
        for (int i = 0; i < taskLookUpTable.length; i++) {
            if (taskLookUpTable[i][0] == 0)
                continue;
            expRngList[i] = new ExponentialDistribution(taskLookUpTable[i][2]);
        }

        for (int i = 0; i < numberOfMobileDevices; i++) {
            int randomTaskType = -1;
            double taskTypeSelector = SimUtils.getRandomDoubleNumber(0, 100);
            double taskTypePercentage = 0;

            for (int j = 0; j < taskLookUpTable.length; j++) {
                taskTypePercentage += taskLookUpTable[j][0];
                if (taskTypeSelector <= taskTypePercentage) {
                    randomTaskType = j;
                    break;
                }
            }

            if (randomTaskType == -1) {
                SimLogger.printLine("Impossible is occurred! no random task type!");
                continue;
            }

            taskTypeOfDevices[i] = randomTaskType;
            double poissonMean = taskLookUpTable[randomTaskType][2];
            double virtualTime = SimSettings.CLIENT_ACTIVITY_START_TIME
                    + SimUtils.getRandomDoubleNumber(0, poissonMean);

            while (virtualTime < simulationTime) {
                int pesNumber = (int) taskLookUpTable[randomTaskType][8];
                long length = (long) taskLookUpTable[randomTaskType][7];
                long inputFileSize = (long) taskLookUpTable[randomTaskType][5];
                long outputFileSize = (long) taskLookUpTable[randomTaskType][6];

                taskList.add(new TaskProperty(virtualTime, i, randomTaskType, pesNumber, length, inputFileSize,
                        outputFileSize));

                double interval = expRngList[randomTaskType].sample();
                if (interval <= 0) {
                    SimLogger.printLine("Impossible is occurred! interval is " + interval);
                    continue;
                }
                virtualTime += interval;
            }
        }
    }

    @Override
    public int getTaskTypeOfDevice(int deviceId) {
        return taskTypeOfDevices[deviceId];
    }
}