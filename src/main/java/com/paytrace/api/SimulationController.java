package com.paytrace.api;

import com.paytrace.api.dto.SimulationRequest;
import com.paytrace.api.dto.SimulationResponse;
import com.paytrace.service.InvalidRequestException;
import com.paytrace.service.SimulationService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/simulations")
public class SimulationController {

    private final SimulationService simulations;

    public SimulationController(SimulationService simulations) {
        this.simulations = simulations;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public SimulationResponse create(@RequestBody SimulationRequest request) {
        if (request == null || request.seed() == null) {
            throw new InvalidRequestException("seed is required");
        }
        return simulations.generate(request.seed(), request.scenarios());
    }
}
