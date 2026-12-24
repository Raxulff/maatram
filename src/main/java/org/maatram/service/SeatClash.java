package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.EventApplicationRepository;
import org.maatram.repository.EventApplicationRepository.SeatTime;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * A student can only be at one place at a time. Finds the seats students already have at the same time as another
 * volunteering, with an hour in between to get from one place to the other.
 */
@Component
public class SeatClash {
    public static final Duration WAY = Duration.ofHours(1);
    private static final Set<EventStatus> TO_COME = EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING);
    private final EventApplicationRepository applications;

    public SeatClash(EventApplicationRepository applications) { this.applications = applications; }

    public static boolean sameTime(Instant start1, Instant end1, Instant start2, Instant end2) {
        return start1.isBefore(end2.plus(WAY)) && start2.isBefore(end1.plus(WAY));
    }
    private static boolean clash(SeatTime s, Event e) { return !s.eventId().equals(e.getId()) && sameTime(s.startAt(), s.endAt(), e.getStartAt(), e.getEndAt()); }

    /** Every seat at a volunteering that is still to come or running now, by student. */
    public Map<Long, List<SeatTime>> seats() {
        Map<Long, List<SeatTime>> m = new HashMap<>();
        for (SeatTime s : applications.seatsHeld(TO_COME, Instant.now())) m.computeIfAbsent(s.studentId(), k -> new ArrayList<>()).add(s);
        return m;
    }
    public List<SeatTime> seatsOf(User student) { return applications.seatsHeldBy(student.getId(), TO_COME, Instant.now()); }

    /** Student id -> the seat they already have at the same time as this volunteering. */
    public Map<Long, SeatTime> at(Event e) {
        Map<Long, SeatTime> m = new HashMap<>();
        for (SeatTime s : applications.seatsHeld(TO_COME, Instant.now())) if (clash(s, e)) m.putIfAbsent(s.studentId(), s);
        return m;
    }
    public static Optional<SeatTime> among(List<SeatTime> seats, Event e) { return seats == null ? Optional.empty() : seats.stream().filter(s -> clash(s, e)).findFirst(); }
    public Optional<SeatTime> of(User student, Event e) { return among(seatsOf(student), e); }
}
