package org.maatram.dto;

import org.maatram.model.ContributionKind;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
public class StudentDtos {
    public record ProfileRequest(@NotBlank @Size(max=120) String name,
                                 @NotBlank @Size(max=200) String college,
                                 @NotBlank @Size(max=120) String branch,
                                 @NotBlank @Size(max=120) String degree,
                                 @Min(1) @Max(8) Integer year,
                                 org.maatram.model.VerificationMode verificationMode,
                                 org.maatram.model.VolunteeringType volunteeringType,
                                 java.util.Map<String, Object> details,
                                 Integer batchStart,
                                 Integer batchEnd,
                                 String phone) {}
    public record ContributionRequest(@NotBlank @Size(max=200) String title,
                                      @Size(max=2000) String description,
                                      @NotNull LocalDate date,
                                      @NotNull @Min(1) @Max(10000) Integer hours,
                                      @Size(max=1000) String proofUrl,
                                      ContributionKind kind,
                                      org.maatram.model.ContributionCategory category) {}
    public record DecisionRequest(String reason, @Size(max=1000) String comment) {}
}
