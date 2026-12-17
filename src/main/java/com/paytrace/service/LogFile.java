package com.paytrace.service;

import java.util.List;
import java.util.Objects;

public record LogFile(String fileName, List<String> lines) {

    public LogFile {
        Objects.requireNonNull(fileName, "fileName");
        lines = List.copyOf(lines);
    }
}
