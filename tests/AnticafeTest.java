import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Проверки расчётов, состояния столиков, бронирования и архива. */
class AnticafeTest {
    private final Instant now = Instant.parse("2026-02-28T23:59:30.900Z");

    @Test
    void invalidInputDoesNotOccupyOrReleaseTable() {
        Anticafe cafe = new Anticafe();
        assertFalse(cafe.seatGuest(0, now, "Гость"));
        assertFalse(cafe.seatGuest(1, now, " "));
        assertTrue(cafe.seatGuest(1, now, "Гость"));
        assertFalse(cafe.seatGuest(1, now, "Другой"));
        assertNull(cafe.finishVisit(1, null));
        assertNull(cafe.finishVisit(1, now.minusSeconds(1)));
        assertFalse(cafe.isTableFree(1));
    }

    @Test
    void durationCountsElapsedMinutesAcrossMidnightAndFractionalSeconds() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Гость");
        assertEquals(0, cafe.getCurrentMinutes(1, now.plusMillis(59999)));
        assertEquals(1, cafe.getCurrentMinutes(1, now.plusSeconds(60)));
        assertEquals(1440, cafe.getCurrentMinutes(1, now.plusSeconds(86400)));
    }

    @Test
    void tariffHasCapAndStartsNewCycle() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Гость");
        assertEquals(50, cafe.getCurrentPrice(1, now.plusSeconds(600)));
        assertEquals(800, cafe.getCurrentPrice(1, now.plusSeconds(160 * 60)));
        assertEquals(800, cafe.getCurrentPrice(1, now.plusSeconds(720 * 60)));
        assertEquals(805, cafe.getCurrentPrice(1, now.plusSeconds(721 * 60)));
    }

    @Test
    void tariffChangesApplyOnlyToNewVisits() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Первый");
        cafe.setPPM(10);
        cafe.seatGuest(2, now, "Второй");
        assertEquals(50, cafe.getCurrentPrice(1, now.plusSeconds(600)));
        assertEquals(100, cafe.getCurrentPrice(2, now.plusSeconds(600)));
        assertEquals(150, cafe.getTotalCurrentPrice(now.plusSeconds(600)));
    }

    @Test
    void invalidSettingsDoNotPartiallyChangeTariff() {
        Anticafe cafe = new Anticafe();
        assertFalse(cafe.configure(10, -1, 720, 120, 30));
        assertEquals(5, cafe.getPPM());
        assertFalse(cafe.setPPM(Integer.MAX_VALUE));
        assertTrue(cafe.configure(10, 900, 600, 90, 20));
        assertEquals(400, cafe.getRezervCost());
    }

    @Test
    void completedVisitsDetermineStatisticsIncludingTies() {
        Anticafe cafe = new Anticafe();
        assertTrue(cafe.getMostPopularTables().isEmpty());
        assertEquals(0, cafe.getAverageVisitMinutes());
        cafe.seatGuest(1, now, "Первый");
        cafe.seatGuest(2, now, "Второй");
        cafe.finishVisit(1, now.plusSeconds(600));
        cafe.finishVisit(2, now.plusSeconds(1200));
        assertEquals(2, cafe.getVisitCount());
        assertEquals(150, cafe.getTotalRevenue());
        assertEquals(15, cafe.getAverageVisitMinutes());
        assertEquals(java.util.List.of(1, 2), cafe.getMostPopularTables());
        assertEquals(java.util.List.of(2), cafe.getMostProfitableTables());
        assertTrue(cafe.isTableFree(1));
        assertNull(cafe.finishVisit(1, now.plusSeconds(1300)));
    }

    @Test
    void reservationPrepaymentIsIncludedInDisplayedAndFinalPrice() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(3600);
        Reservation reservation = cafe.createReservation(1, "Гость", start, now);
        assertNotNull(reservation);
        assertTrue(cafe.seatByReservation(1, "Гость", start, start));
        assertEquals(reservation.getPrepayment(), cafe.getCurrentPrice(1, start));
        assertEquals(reservation.getPrepayment(), cafe.finishVisit(1, start).getTotalRubles());
        assertEquals(reservation.getPrepayment(), cafe.getTotalRevenue());
    }

    @Test
    void cancellationUsesExactRefundBoundary() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(4 * 3600);
        cafe.createReservation(1, "Первый", start, now);
        assertEquals(CancellationResult.REFUNDED,
                cafe.cancelReservation(1, "Первый", start, start.minusSeconds(7201)));
        cafe.createReservation(1, "Второй", start, now);
        assertEquals(CancellationResult.NOT_REFUNDED,
                cafe.cancelReservation(1, "Второй", start, start.minusSeconds(7200)));
        assertEquals(300, cafe.getTotalRevenue());
    }

    @Test
    void reservationsRejectDuplicatesAndExpireOnlyOnce() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(3600);
        assertNotNull(cafe.createReservation(1, "Первый", start, now));
        assertNull(cafe.createReservation(1, "Второй", start, now));
        assertEquals(0, cafe.cleanupExpiredReservations(start.plusSeconds(1800)));
        assertEquals(1, cafe.cleanupExpiredReservations(start.plusSeconds(1801)));
        assertEquals(0, cafe.cleanupExpiredReservations(start.plusSeconds(1802)));
        assertEquals(300, cafe.getTotalRevenue());
    }

    @Test
    void archiveRestoresVisitsAndRetainedPrepayments(@TempDir Path directory) throws Exception {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Имя с кириллицей ' SQL");
        cafe.finishVisit(1, now.plusSeconds(600));
        Instant start = now.plusSeconds(3600);
        cafe.createReservation(2, "Бронь", start, now);
        cafe.cleanupExpiredReservations(start.plusSeconds(1801));
        String file = directory.resolve("archive.db").toString();
        cafe.saveArchive(file);
        Anticafe loaded = new Anticafe();
        loaded.loadArchive(file);
        assertEquals(1, loaded.getVisitCount());
        assertEquals(350, loaded.getTotalRevenue());
        loaded.loadArchive(file);
        assertEquals(350, loaded.getTotalRevenue());
    }

    @Test
    void failedSavePreservesPreviousArchive(@TempDir Path directory) throws Exception {
        VisitStorage storage = new VisitStorage();
        String file = directory.resolve("archive.db").toString();
        ArrayList<Visit> valid = new ArrayList<>();
        valid.add(new Visit(1, 10, 50, "Гость"));
        storage.save(valid, file);
        ArrayList<Visit> invalid = new ArrayList<>();
        invalid.add(new Visit(2, 20, 100, null));
        assertThrows(java.io.IOException.class, () -> storage.save(invalid, file));
        assertEquals(1, storage.load(file).size());
        assertEquals("Гость", storage.load(file).get(0).getGuestName());
    }
}
