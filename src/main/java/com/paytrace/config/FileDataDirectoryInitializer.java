package com.paytrace.config;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The file profile stores H2 under {@code ./data}. That directory has to
 * exist before the datasource opens the file.
 */
public final class FileDataDirectoryInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        boolean fileProfile = Arrays.asList(context.getEnvironment().getActiveProfiles()).contains("file");
        if (!fileProfile) {
            return;
        }
        try {
            Files.createDirectories(Path.of("data"));
        } catch (IOException ex) {
            throw new IllegalStateException("Could not create the data directory", ex);
        }
    }
}
