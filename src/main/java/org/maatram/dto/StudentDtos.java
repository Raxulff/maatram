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
                                 String phone,
                                 Boolean lateral) {}
    public record ContributionRequest(@NotBlank @Size(max=200) String title,
                                      @Size(max=2000) String description,
                                      @NotNull LocalDate date,
                                      @Size(max=1000) String proofUrl,
                                      ContributionKind kind,
                                      org.maatram.model.ContributionCategory category) {}
    /** One card of the contribution wizard. Which fields matter depends on the category. */
    public record WorkEntry(@NotNull org.maatram.model.ContributionCategory category, Integer year,
                            @Size(max=120) String place, @Min(1) @Max(100000) Integer count, @Size(max=120) String period,
                            @Size(max=200) String title, @Size(max=2000) String description, @Size(max=1000) String proofUrl) {}
    /** Everything the student did, sent together at the end of the wizard. */
    public record BatchRequest(@NotNull @Size(min=1, max=60) java.util.List<@jakarta.validation.Valid WorkEntry> entries) {}
    /** Volunteering with another organisation, claimed by a verified student; the zone in-charge checks it. */
    public record OutsideRequest(@Size(max=120) String organisation, @NotBlank @Size(max=200) String title,
                                 @NotNull LocalDate date, @Size(max=2000) String description, @Size(max=1000) String proofUrl,
                                 org.maatram.model.ContributionCategory category) {}
    public record DecisionRequest(String reason, @Size(max=1000) String comment) {}
}
