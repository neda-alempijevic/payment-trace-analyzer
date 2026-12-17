package com.paytrace.api;

import com.paytrace.api.dto.AnalysisCreatedResponse;
import com.paytrace.api.dto.AnalysisRequest;
import com.paytrace.api.dto.AnalysisRunResponse;
import com.paytrace.api.dto.SimulationResponse;
import com.paytrace.api.dto.TransactionDetailResponse;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import com.paytrace.service.AnalysisService;
import com.paytrace.service.InvalidRequestException;
import com.paytrace.service.LogFile;
import com.paytrace.service.SimulationService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class AnalysisController {

    private final AnalysisService analyses;
    private final SimulationService simulations;

    public AnalysisController(AnalysisService analyses, SimulationService simulations) {
        this.analyses = analyses;
        this.simulations = simulations;
    }

    @PostMapping(value = "/analyses", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AnalysisCreatedResponse analyze(@RequestBody AnalysisRequest request) {
        if (request == null || request.simulationId() == null) {
            throw new InvalidRequestException("simulationId is required");
        }
        return analyses.analyzeSimulation(request.simulationId());
    }

    @PostMapping(value = "/analyses", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnalysisCreatedResponse upload(@RequestPart(value = "files", required = false) List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw new InvalidRequestException("Upload is empty");
        }
        if (files.size() > 4) {
            throw new InvalidRequestException("Upload accepts 1 to 4 log files");
        }
        List<LogFile> logs = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String text = read(file);
            if (text.isBlank()) {
                continue;
            }
            logs.add(new LogFile(fileName(file), lines(text)));
        }
        if (logs.isEmpty()) {
            throw new InvalidRequestException("Upload is empty");
        }
        return analyses.analyzeUpload(logs);
    }

    @GetMapping("/analyses/{id}")
    public AnalysisRunResponse get(@PathVariable UUID id,
                                   @RequestParam(required = false) Outcome outcome,
                                   @RequestParam(required = false) Severity severity) {
        return analyses.getRun(id, outcome, severity);
    }

    @GetMapping("/analyses/{id}/transactions/{key}")
    public TransactionDetailResponse transaction(@PathVariable UUID id, @PathVariable String key) {
        return analyses.getTransaction(id, key);
    }

    @PostMapping("/demo")
    public AnalysisRunResponse demo(@RequestParam("seed") long seed,
                                    @RequestParam(name = "noise", defaultValue = "false") boolean noise) {
        SimulationResponse simulation = simulations.generate(seed, List.of(), noise);
        AnalysisCreatedResponse created = analyses.analyzeSimulation(simulation.simulationId());
        return analyses.getRun(created.runId(), null, null);
    }

    private static String fileName(MultipartFile file) {
        String original = file.getOriginalFilename();
        if (original == null || original.isBlank()) {
            throw new InvalidRequestException("Only .log files are accepted");
        }
        String name = Path.of(original).getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".log")) {
            throw new InvalidRequestException("Only .log files are accepted");
        }
        return name;
    }

    private static String read(MultipartFile file) {
        try {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new InvalidRequestException("Upload could not be read");
        }
    }

    private static List<String> lines(String text) {
        return new BufferedReader(new StringReader(text)).lines().toList();
    }
}
