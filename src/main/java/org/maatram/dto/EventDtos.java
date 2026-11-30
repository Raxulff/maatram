package org.maatram.dto;

import jakarta.validation.constraints.*;
import org.maatram.model.ApplicationResponse;
import java.time.Instant;

public class EventDtos {
    public record EventRequest(
            @NotBlank String title, String description, @NotBlank String venue, String zone,
            @NotNull Instant startAt, @NotNull Instant endAt, @NotNull Instant applyDeadline,
            @NotNull @Min(1) Integer capacity, @Min(0) Integer buffer, String whatsappLink, String locationLink,
            Double venueLat, Double venueLng) {}

    public record InstructionRequest(@NotNull org.maatram.model.EventInstruction.Type type,
                                     @NotBlank @Size(max = 4000) String urlOrText) {}
    /** Only ever returned to SELECTED students. */
    public record EventDetails(String whatsappLink, java.util.List<org.maatram.model.EventInstruction> instructions) {}

    public record ManualAddRequest(Long studentId, String email, String reason) {}
    public record ReasonRequest(String reason) {}

    public record ApplyRequest(@NotNull ApplicationResponse response, org.maatram.model.Eagerness eagerness) {}

    /** Student-facing view. Deliberately excludes whatsappLink (visible to SELECTED students only, P4). */
    public record StudentEventView(Long id, String title, String description, String venue, String zone, String locationLink,
                                   Instant startAt, Instant endAt, Instant applyDeadline, String status,
                                   String myResponse, String myStatus, String myEagerness, int editsLeft,
                                   String availability, Double distanceKm, Integer travelKm, String distanceFrom,
                                   Integer capacity, long joined, boolean autoJoined) {}
}
