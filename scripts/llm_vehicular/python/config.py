def getConfiguration(configType):
    if configType == 1:
        # Path to the simulation results directory containing ite1, ite2, ...
        # Use "../sim_results" if running LlmMainApp directly, or
        # "../output/<timestamp_folder>" if running via run_scenarios.sh
        return "../sim_results"
    elif configType == 2:
        # Number of simulation iterations (matches folder count: ite1, ite2, ...)
        return 1
    elif configType == 3:
        # Minimum number of vehicles (matches min_number_of_mobile_devices)
        return 20
    elif configType == 4:
        # Vehicle step size (matches mobile_device_counter_size)
        return 20
    elif configType == 5:
        # Maximum number of vehicles (matches max_number_of_mobile_devices)
        return 200
    elif configType == 6:
        # X-axis label for line plots
        return "Number of Vehicles"
    elif configType == 7:
        # Simulation scenario name (matches simulation_scenarios)
        return ["LLM_HIGHWAY_SCENARIO"]
    elif configType == 8:
        # Orchestrator policies (matches orchestrator_policies in default_config.properties)
        return [
            "MOBILITY_LLM_AWARE",
            "GAME_THEORY",
            "MAB",
            "WMA",
            "RANDOM",
            "ONLY_EDGE",
            "ONLY_CLOUD_CN",
        ]
    elif configType == 9:
        # Human-readable legend labels corresponding 1-to-1 with configType == 8
        return [
            "Mobility-LLM-Aware",
            "Game Theory",
            "MAB",
            "WMA",
            "Random",
            "Only Edge (RSU)",
            "Only Cloud (CN)",
        ]
    elif configType == 10:
        # Line styles, markers, and colors (must have 7 entries to match 7 policies)
        return ["r-o", "b-s", "g-^", "m-d", "c-v", "y-p", "k-x"]
    elif configType == 11:
        # Road segment attractiveness types (0, 1, 2 in edge_devices.xml)
        return ["Free-Flow Highway", "Moderate Traffic", "Congested Bottleneck"]
