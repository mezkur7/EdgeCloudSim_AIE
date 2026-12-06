/* SPDX-License-Identifier: GPL-3.0-or-later */
package edu.boun.edgecloudsim.applications.llm_vehicular;

import edu.boun.edgecloudsim.edge_client.Task;

/** Implements the sample policy's upper-confidence-bound arm selection. */
public class MultiArmedBanditHelper {
	private static final double BETA = 1;

	private double MAX_TASK_LENGTH;
	private double MIN_TASK_LENGTH;

	// [EDGE, CLOUD_VIA_RSU, CLOUD_VIA_CN]
	private int[] K_tn = { 0, 0, 0 };
	private double[] U_tn = { 0, 0, 0 };
	private int t = 1;
	private boolean isInitialized;

	public MultiArmedBanditHelper(double minTaskLength, double maxTaskLength) {
		if (!Double.isFinite(minTaskLength) || !Double.isFinite(maxTaskLength)
				|| maxTaskLength <= minTaskLength) {
			throw new IllegalArgumentException("Maximum task length must be greater than the minimum length");
		}
		MIN_TASK_LENGTH = minTaskLength;
		MAX_TASK_LENGTH = maxTaskLength;
		isInitialized = false;
	}

	public synchronized boolean isInitialized() {
		return isInitialized;
	}

	public synchronized void initialize(double[] expectedDelays, double taskLength) {
		if (expectedDelays == null || expectedDelays.length != K_tn.length) {
			throw new IllegalArgumentException("Expected delays must contain exactly three values");
		}
		validatePositiveFinite(taskLength, "Task length");
		for (int i = 0; i < K_tn.length; i++) {
			if (!Double.isFinite(expectedDelays[i]) || expectedDelays[i] < 0) {
				throw new IllegalArgumentException("Expected delays must be finite and non-negative");
			}
			K_tn[i] = 1;
			U_tn[i] = expectedDelays[i] / taskLength;
		}
		isInitialized = true;
	}

	public synchronized int runUCB(double taskLength) {
		validatePositiveFinite(taskLength, "Task length");
		if (!isInitialized) {
			initialize(new double[] { 0.5, 1.0, 1.0 }, taskLength);
		}
		int result = 0;
		double minUtilityFunctionValue = Double.MAX_VALUE;

		for (int i = 0; i < K_tn.length; i++) {
			double U_t = U_tn[i] - Math.sqrt((BETA * (1 - normalizeTaskLength(taskLength)) * Math.log(t)) / K_tn[i]);
			if (U_t < minUtilityFunctionValue) {
				minUtilityFunctionValue = U_t;
				result = i;
			}
		}

		return result;
	}

	public synchronized void updateUCB(Task task, double serviceTime) {
		if (task == null) {
			throw new IllegalArgumentException("Task cannot be null");
		}
		double taskLength = task.getCloudletLength();
		validatePositiveFinite(taskLength, "Task length");
		int choice = 0;

		switch (task.getAssociatedDatacenterId()) {
			case LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_CN:
				choice = 2;
				break;
			case LlmEdgeOrchestrator.CLOUD_DATACENTER_VIA_RSU:
				choice = 1;
				break;
			case LlmEdgeOrchestrator.EDGE_DATACENTER_ID:
				choice = 0;
				break;
			default:
				return; // Ignore local OBU tasks in 3-arm remote MAB
		}

		if (serviceTime == 0) {
			if (task.getTaskType() == 0)
				serviceTime = 1.25;
			else if (task.getTaskType() == 1)
				serviceTime = 2;
			else
				serviceTime = 2.75;
		}

		validatePositiveFinite(serviceTime, "Service time");
		updateUtility(choice, serviceTime / taskLength);

		if (!Double.isFinite(U_tn[choice])) {
			throw new IllegalStateException("The MAB utility calculation produced a non-finite value");
		}

		t++;
	}

	void updateUtility(int choice, double normalizedServiceTime) {
		if (choice < 0 || choice >= K_tn.length) {
			throw new IllegalArgumentException("Unknown bandit arm: " + choice);
		}
		if (!Double.isFinite(normalizedServiceTime) || normalizedServiceTime < 0) {
			throw new IllegalArgumentException("Normalized service time must be finite and non-negative");
		}
		U_tn[choice] = (U_tn[choice] * K_tn[choice] + normalizedServiceTime)
				/ (K_tn[choice] + 1);
		K_tn[choice]++;
	}

	private double normalizeTaskLength(double taskLength) {
		double result = (taskLength - MIN_TASK_LENGTH) / (MAX_TASK_LENGTH - MIN_TASK_LENGTH);
		return Math.max(Math.min(result, 1), 0);
	}

	private static void validatePositiveFinite(double value, String name) {
		if (!Double.isFinite(value) || value <= 0) {
			throw new IllegalArgumentException(name + " must be a positive finite value");
		}
	}
}