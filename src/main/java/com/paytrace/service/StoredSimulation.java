package com.paytrace.service;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public record StoredSimulation(UUID id, long seed, Path directory, List<String> fileNames) {

    public StoredSimulation {
        fileNames = List.copyOf(fileNames);
    }
}
