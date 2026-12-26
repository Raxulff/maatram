package org.maatram.dto;

import jakarta.validation.constraints.*;
import org.maatram.model.ApplicationResponse;
import java.time.Instant;

public class EventDtos {
    public record EventRequest(
            @NotBlank @Size(max = 200) String title, @Size(max = 4000) String description, @NotBlank @Size(max = 250) String venue, @Size(max = 250) String zone,
            @NotNull Instant startAt, Instant endAt, Instant applyDeadline,
            @NotNull @Min(1) @Max(5000) Integer capacity, @Min(0) @Max(5000) Integer buffer, @Size(max = 250) String whatsappLink, @Size(max = 1000) String locationLink,
            Double venueLat, Double venueLng, Boolean privateVisit) {}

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
                                   Integer capacity, long joined, boolean autoJoined,
                                   Instant confirmBy, boolean confirmed, boolean lateDrop,
                                   boolean privateVisit, Boolean withinRange, String priority,
                                   /** Seats nobody has: the first student who says yes has one. */ int openSeats,
                                   /** Another volunteering at that time where the student has a seat. */ String clash,
                                   /** Why the student has a seat or not (see SeatReason). */ java.util.Map<String, Object> why, /** A practice run: nothing here counts. */ boolean practice,
                                   /** Marked present, with or without a seat: this student has a certificate. */ boolean present,
                                   /** Home visits only: HIDDEN, ASKED, SHOWN or GONE (see HomeVisitService). */ String address,
                                   /** Home visits and More points first, before the seats are given: the volunteering this student has a seat at, so the others go first here. */ String rest, boolean restMissed,
                                   /** Before the seats are given: my count, the first volunteering in it that is still to come, and whether I missed a seat since I was there the last time. */ Integer count, String next, boolean missed,
                                   /** The points for coming; 0 when there are none to get. */ int worth,
                                   /** The seat was not confirmed in time, so it went to the next student. */ boolean released) {}
}
