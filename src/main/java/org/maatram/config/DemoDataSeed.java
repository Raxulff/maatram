package org.maatram.config;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.service.AllocationService;
import org.maatram.service.AttendanceService;
import org.maatram.service.SpocService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.*;

/**
 * Demo data for presentations (SEED_DEMO=true): 820 students across the colleges (batches starting 2024 to 2026,
 * 500 verified), their volunteering records, and 10 events in every stage, run through the real allocation,
 * SPOC and attendance logic. Students have no phone, no real email and cannot sign in. Runs once.
 */
@Component
public class DemoDataSeed {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeed.class);
    static final String DOMAIN = "@demo.maatram.invalid";
    private final boolean enabled;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private org.maatram.repository.AuditLogRepository auditRepo;
    private final UserRepository users; private final StudentProfileRepository profiles; private final CollegeRepository colleges;
    private final ContributionRepository contributions; private final EventRepository events; private final EventApplicationRepository applications;
    private final AllocationService allocation; private final AttendanceService attendance; private final SpocService spocs;

    public DemoDataSeed(@Value("${maatram.seed-demo:false}") boolean enabled, UserRepository users, StudentProfileRepository profiles,
                        CollegeRepository colleges, ContributionRepository contributions, EventRepository events,
                        EventApplicationRepository applications, AllocationService allocation, AttendanceService attendance, SpocService spocs) {
        this.enabled = enabled; this.users = users; this.profiles = profiles; this.colleges = colleges; this.contributions = contributions;
        this.events = events; this.applications = applications; this.allocation = allocation; this.attendance = attendance; this.spocs = spocs;
    }

    private static String norm(String v) { return org.maatram.service.Names.key(v); }

    private static final String[] FIRST = {"Aarthi","Abinaya","Ajay","Akash","Anitha","Anu","Arjun","Arun","Bala","Bharath","Deepa","Deepak","Dharani","Dhivya",
        "Dinesh","Divya","Gayathri","Gokul","Gowtham","Hari","Harini","Hema","Indhu","Jaya","Jeeva","Kamal","Kani","Karthik","Kavin","Kaviya","Keerthana",
        "Kishore","Lakshmi","Logesh","Madhu","Mani","Meena","Mohan","Monisha","Naveen","Nandhini","Nithya","Pavithra","Pooja","Prakash","Praveen","Priya",
        "Rahul","Ramya","Ranjith","Revathi","Sakthi","Sangeetha","Santhosh","Saranya","Sathish","Selvi","Shalini","Sneha","Sowmiya","Sri","Subash","Surya",
        "Swathi","Tamil","Tharun","Uma","Vasanth","Vignesh","Vijay","Vinoth","Yamini","Yogesh"};
    private static final String[][] DEGREES = {{"BE","CSE"},{"BE","ECE"},{"BE","EEE"},{"BE","Mechanical"},{"B.Tech","IT"},{"B.Tech","AI & DS"},
        {"B.Sc","Computer Science"},{"B.Sc","Mathematics"},{"BCA","Computer Applications"},{"B.Com","Commerce"},{"BA","English"}};
    private static final Map<ContributionCategory, String[]> TITLES = Map.of(
        ContributionCategory.PHYSICAL_VERIFICATION, new String[]{"Home visit for scholarship verification", "Verified a family's documents in person"},
        ContributionCategory.TELE_VERIFICATION, new String[]{"Phone verification of 12 applicants", "Tele-verification calls for new students"},
        ContributionCategory.PALM_SEED, new String[]{"Planted palm seeds along the lake", "Palm seed drive at the river bank"},
        ContributionCategory.SCHOOL_VISIT, new String[]{"Taught basic computers at a government school", "Career guidance session for class 12"},
        ContributionCategory.OTHER, new String[]{"Blood donation camp volunteer", "Food drive packing", "Library book sorting"});

    private static final String[] PLACES = {"Tambaram", "Avadi", "Poonamallee", "Chengalpattu", "Kanchipuram", "Tiruvallur", "Velachery", "Ambattur", "Guduvanchery", "Sriperumbudur"};

    @EventListener(ApplicationReadyEvent.class)
    @org.springframework.core.annotation.Order(10)
    public void seed() {
        if (!enabled || users.findByEmail("demo.0001" + DOMAIN).isPresent()) return;
        // demo data was made before; some of it was deleted on purpose. Never make it again.
        if (users.findAll().stream().anyMatch(u -> u.getEmail() != null && u.getEmail().endsWith(DOMAIN))
                || (auditRepo != null && auditRepo.existsByActionAndBeforeState("ACCOUNT_DELETED", "demo.0001" + DOMAIN))) return;
        List<College> cols = colleges.findAll();
        User mod = users.findAll().stream().filter(u -> u.getRole() == Role.MODERATOR && u.getStaffStatus() == null).findFirst().orElse(null);
        if (cols.isEmpty() || mod == null) return;
        long t0 = System.currentTimeMillis();
        Random rnd = new Random(2026);
        Map<String, User> anchor = new HashMap<>(), zoneIc = new HashMap<>();
        for (User u : users.findAll()) {
            if (u.getRole() == Role.ANCHOR) anchor.put(norm(u.getCollege()), u);
            if (u.getRole() == Role.ZONE_INCHARGE) zoneIc.put(norm(u.getZone()), u);
        }
        Instant now = Instant.now();

        // ---- 820 students, 500 verified ----
        List<Boolean> verifiedFlags = new ArrayList<>();
        for (int i = 0; i < 820; i++) verifiedFlags.add(i < 500);
        Collections.shuffle(verifiedFlags, rnd);
        List<StudentProfile> verified = new ArrayList<>();
        Map<Long, String> zoneOfUser = new HashMap<>();
        Map<String, Integer> nameCount = new HashMap<>();
        for (int i = 1; i <= 820; i++) {
            College c = cols.get(rnd.nextInt(cols.size()));
            User u = users.save(new User(String.format("demo.%04d", i) + DOMAIN));
            String name = FIRST[rnd.nextInt(FIRST.length)] + " " + (char) ('A' + rnd.nextInt(26));
            int n = nameCount.merge(name, 1, Integer::sum);
            if (n > 1) name = name + " " + (char) ('A' + rnd.nextInt(26));
            String[] deg = DEGREES[rnd.nextInt(DEGREES.length)];
            int start = 2024 + rnd.nextInt(3);
            StudentProfile p = new StudentProfile();
            p.setUser(u); p.setName(name); p.setCollege(c.getName()); p.setDegree(deg[0]); p.setBranch(deg[1]);
            p.setBatchStart(start); p.setBatchEnd(start + 4);
            if (verifiedFlags.get(i - 1)) {
                p.setStatus(ProfileStatus.VERIFIED);
                User a = anchor.get(norm(c.getName()));
                p.setVerifiedBy(a == null ? mod.getId() : a.getId());
                p.setVerifiedAt(now.minus(Duration.ofDays(5 + rnd.nextInt(200))));
            } else p.setStatus(ProfileStatus.PENDING);
            p = profiles.save(p);
            zoneOfUser.put(u.getId(), c.getZone());
            if (p.getStatus() == ProfileStatus.VERIFIED) verified.add(p);
        }

        // ---- their volunteering records: accepted, waiting and rejected ----
        ContributionCategory[] cats = {ContributionCategory.PHYSICAL_VERIFICATION, ContributionCategory.TELE_VERIFICATION,
            ContributionCategory.PALM_SEED, ContributionCategory.SCHOOL_VISIT, ContributionCategory.OTHER};
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        for (StudentProfile p : verified) {
            int k = rnd.nextInt(5);
            for (int j = 0; j < k; j++) {
                ContributionCategory cat = cats[rnd.nextInt(cats.length)];
                LocalDate from = LocalDate.of(p.getBatchStart(), 7, 1);
                long span = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(from, today));
                Contribution c = new Contribution();
                c.setStudent(p.getUser()); c.setCategory(cat); c.setKind(ContributionKind.PREVIOUS);
                String[] t = TITLES.get(cat); c.setTitle(t[rnd.nextInt(t.length)]); c.setDescription("Done with the Maatram team.");
                c.setDate(from.plusDays(rnd.nextInt((int) Math.min(span, 900)))); c.setYear(c.getDate().getYear());
                if (cat == ContributionCategory.PHYSICAL_VERIFICATION) { c.setPlace(PLACES[rnd.nextInt(PLACES.length)]); c.setCount(1 + rnd.nextInt(12)); c.setTitle("Physical verification at " + c.getPlace()); }
                if (cat == ContributionCategory.TELE_VERIFICATION) { c.setCount(5 + rnd.nextInt(40)); c.setTitle("Tele-verification: " + c.getCount() + " calls"); }
                int roll = rnd.nextInt(100);
                User zi = zoneIc.get(norm(zoneOfUser.get(p.getUser().getId())));
                if (roll < 65) { c.setStatus(ContributionStatus.VERIFIED); c.setVerifiedBy(zi == null ? mod.getId() : zi.getId()); c.setVerifiedAt(now.minus(Duration.ofDays(rnd.nextInt(60)))); c.setVerificationComment("Verified"); }
                else if (roll < 90) c.setStatus(ContributionStatus.PENDING);
                else { c.setStatus(ContributionStatus.REJECTED); c.setRejectReason("Please add a photo or a signed letter as proof"); c.setVerifiedBy(zi == null ? mod.getId() : zi.getId()); c.setVerifiedAt(now.minus(Duration.ofDays(rnd.nextInt(60)))); }
                contributions.save(c);
            }
        }

        // ---- 10 events in every stage ----
        record Plan(String title, String venue, String zones, int startInDays, EventStatus target, int cap, int buf, int applicants) {}
        List<Plan> plans = List.of(
            new Plan("Adyar river palm seed drive", "Adyar Eco Park, Chennai", "Zone 1, Zone 2", -70, EventStatus.COMPLETED, 40, 10, 95),
            new Plan("Government school science day", "GHS Saibaba Colony, Coimbatore", "Zone 3", -45, EventStatus.COMPLETED, 25, 6, 45),
            new Plan("Marina beach clean-up", "Marina Beach, Chennai", "Zone 1, Zone 2, Zone 3, Zone 4", -20, EventStatus.COMPLETED, 60, 15, 150),
            new Plan("Scholarship tele-verification drive", "Maatram Office, Chennai", "Zone 2", 0, EventStatus.ONGOING, 30, 8, 70),
            new Plan("Pallikaranai lake restoration", "Pallikaranai Marsh, Chennai", "Zone 1, Zone 2", 6, EventStatus.ALLOCATED, 35, 10, 85),
            new Plan("Campus blood donation camp", "Sathyabama University, Chennai", "Zone 4", 9, EventStatus.ALLOCATED, 15, 5, 30),
            new Plan("Coimbatore tree plantation", "Siruvani Road, Coimbatore", "Zone 3", 12, EventStatus.APPLICATIONS_CLOSED, 30, 8, 40),
            new Plan("Library reading week", "Anna Centenary Library, Chennai", "Zone 1, Zone 2, Zone 3, Zone 4", 20, EventStatus.PUBLISHED, 50, 10, 60),
            new Plan("Village health survey", "Tiruchengode villages", "Zone 2, Zone 3", 25, EventStatus.PUBLISHED, 20, 5, 25),
            new Plan("Annual volunteers meet", "Maatram Office, Chennai", "Zone 1, Zone 2, Zone 3, Zone 4", 40, EventStatus.DRAFT, 100, 0, 0));
        Eagerness[] eager = {Eagerness.LOW, Eagerness.MEDIUM, Eagerness.MEDIUM, Eagerness.HIGH, Eagerness.HIGH, Eagerness.MEDIUM, Eagerness.LOW, Eagerness.HIGH};
        for (Plan pl : plans) {
            Instant start = now.plus(Duration.ofDays(pl.startInDays())).minus(Duration.ofHours(pl.startInDays() == 0 ? 1 : 0));
            Event e = new Event();
            e.setTitle(pl.title()); e.setVenue(pl.venue()); e.setZone(pl.zones()); e.setCreatedBy(mod.getId());
            e.setDescription("Join the Maatram team for " + pl.title().toLowerCase() + ". Water, food and travel support are provided.");
            e.setLocationLink("https://maps.google.com/?q=" + pl.venue().replace(' ', '+').replace(",", ""));
            e.setWhatsappLink("https://chat.whatsapp.com/maatram-demo");
            e.setStartAt(start); e.setEndAt(start.plus(Duration.ofHours(4)));
            e.setApplyDeadline(pl.target() == EventStatus.PUBLISHED ? now.plus(Duration.ofDays(pl.startInDays() - 7)) : start.minus(Duration.ofDays(5)));
            e.setCapacity(pl.cap()); e.setBuffer(pl.buf());
            e.setStatus(pl.target() == EventStatus.DRAFT ? EventStatus.DRAFT : EventStatus.PUBLISHED);
            e = events.save(e);
            if (pl.applicants() == 0) continue;
            List<StudentProfile> pool = new ArrayList<>(verified.stream().filter(p -> org.maatram.service.EventZones.forZone(pl.zones(), zoneOfUser.get(p.getUser().getId()))).toList());
            Collections.shuffle(pool, rnd);
            for (StudentProfile p : pool.subList(0, Math.min(pl.applicants(), pool.size()))) {
                EventApplication a = new EventApplication();
                a.setEvent(e); a.setStudent(p.getUser());
                boolean yes = rnd.nextInt(100) < 92;
                a.setResponse(yes ? ApplicationResponse.ACCEPTED : ApplicationResponse.DECLINED);
                a.setStatus(yes ? ApplicationStatus.APPLIED : ApplicationStatus.WITHDRAWN);
                if (yes) a.setEagerness(eager[rnd.nextInt(eager.length)]);
                a.setAppliedAt(e.getApplyDeadline().minus(Duration.ofHours(1 + rnd.nextInt(24 * 9))));
                applications.save(a);
            }
            if (pl.target() == EventStatus.PUBLISHED) continue;
            e.setStatus(EventStatus.APPLICATIONS_CLOSED); events.save(e);
            if (pl.target() == EventStatus.APPLICATIONS_CLOSED) continue;
            allocation.run(mod, e.getId());
            spocs.autoAssign(mod, e.getId(), rnd);
            if (pl.target() == EventStatus.ALLOCATED) {           // two selected students give up: the buffer moves up
                List<EventApplication> sel = applications.findByEvent(e).stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED).toList();
                for (int d = 0; d < Math.min(2, sel.size()); d++) allocation.declineAfterAllocation(sel.get(d).getStudent(), sel.get(d));
                spocs.autoAssign(mod, e.getId(), rnd);
                continue;
            }
            attendance.open(mod, e.getId());
            int presentPct = pl.target() == EventStatus.ONGOING ? 55 : 86;
            for (EventApplication a : applications.findByEvent(e)) {
                if (a.getStatus() != ApplicationStatus.SELECTED || rnd.nextInt(100) >= presentPct) continue;
                attendance.manual(mod, e.getId(), a.getStudent().getEmail(), rnd.nextInt(10) == 0 ? AttendanceStatus.LATE : AttendanceStatus.PRESENT, "Checked in at the venue");
            }
            if (pl.target() == EventStatus.COMPLETED) attendance.complete(mod, e.getId());
        }
        log.info("Demo data ready: 820 students (500 verified) and 10 events in {} ms", System.currentTimeMillis() - t0);
    }
}
