package com.example.gabackend.dto;

import com.example.gabackend.model.FireProject;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ProjectBillingRequest(String requestId, FireProject project, Integer paymentCycleMonths,
                                    List<Line> receivables) {
    public record Line(String quarter, LocalDate start, LocalDate end, BigDecimal amount, LocalDate due) {}
}
