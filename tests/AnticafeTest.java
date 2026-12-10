import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Проверки расчётов, состояния столиков, бронирования и архива. */
class AnticafeTest {
    private final Instant now = Instant.parse("2026-02-28T23:59:30.900Z");

    /** Неверные данные не занимают и не освобождают столик. */
    @Test
    void invalidInputDoesNotOccupyOrReleaseTable() {
        Anticafe cafe = new Anticafe();
        assertFalse(cafe.seatGuest(0, now, "Гость"));
        assertFalse(cafe.seatGuest(1, now, " "));
        assertTrue(cafe.seatGuest(1, now, "Гость"));
        assertFalse(cafe.seatGuest(1, now, "Другой"));
        assertTrue(cafe.finishVisit(1, null).isEmpty());
        assertTrue(cafe.finishVisit(1, now.minusSeconds(1)).isEmpty());
        assertFalse(cafe.isTableFree(1));
    }

    /** Длительность считается в полных минутах, в том числе при переходе через полночь. */
    @Test
    void durationCountsElapsedMinutesAcrossMidnightAndFractionalSeconds() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Гость");
        assertEquals(0, cafe.getCurrentMinutes(1, now.plusMillis(59999)).orElseThrow());
        assertEquals(1, cafe.getCurrentMinutes(1, now.plusSeconds(60)).orElseThrow());
        assertEquals(1440, cafe.getCurrentMinutes(1, now.plusSeconds(86400)).orElseThrow());
    }

    /** Тариф ограничивает стоимость цикла и начинает новый расчёт после его окончания. */
    @Test
    void tariffHasCapAndStartsNewCycle() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Гость");
        assertEquals(50, cafe.getCurrentPrice(1, now.plusSeconds(600)).orElseThrow());
        assertEquals(800, cafe.getCurrentPrice(1, now.plusSeconds(160 * 60)).orElseThrow());
        assertEquals(800, cafe.getCurrentPrice(1, now.plusSeconds(720 * 60)).orElseThrow());
        assertEquals(805, cafe.getCurrentPrice(1, now.plusSeconds(721 * 60)).orElseThrow());
    }

    @Test
    void highCapDoesNotCauseJumpAtCycleBoundary() {
        Tariff tariff = new Tariff(10, 60, 5);
        assertEquals(40, tariff.calculatePrice(4));
        assertEquals(50, tariff.calculatePrice(5));
        assertEquals(60, tariff.calculatePrice(6));
        assertThrows(IllegalArgumentException.class, () -> tariff.calculatePrice(-1));
    }

    @Test
    void largePriceIsExactInActiveTotalsAndSQLite(@TempDir Path directory) throws Exception {
        int max = Integer.MAX_VALUE;
        long expected = (long) max * max;
        assertEquals(expected, new Tariff(max, max, 1).calculatePrice(max));
        assertEquals(max, new Tariff(max, max, 5).calculatePrice(4));
        Anticafe cafe = new Anticafe();
        assertTrue(cafe.configure(max, max, 1, 0, 0));
        assertTrue(cafe.seatGuest(1, now, "Первый"));
        assertTrue(cafe.seatGuest(2, now, "Второй"));
        Instant end = now.plusSeconds(max * 60L);
        assertEquals(expected, cafe.getCurrentPrice(1, end).orElseThrow());
        assertEquals(2 * expected, cafe.getTotalCurrentPrice(end));
        assertTrue(cafe.seatGuest(3, now, "Третий"));
        assertThrows(ArithmeticException.class, () -> cafe.getTotalCurrentPrice(end));
        Instant outOfRange = end.plusSeconds(60);
        assertTrue(cafe.finishVisit(1, outOfRange).isEmpty());
        assertFalse(cafe.isTableFree(1));
        assertEquals(expected, cafe.finishVisit(1, end).orElseThrow().totalRubles());
        String file = directory.resolve("large.db").toString();
        cafe.saveArchive(file);
        Anticafe loaded = new Anticafe();
        loaded.loadArchive(file);
        assertEquals(expected, loaded.getTotalRevenue());
    }

    /** Новый тариф не меняет цену уже начатого визита. */
    @Test
    void tariffChangesApplyOnlyToNewVisits() {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Первый");
        assertTrue(cafe.configure(10, 60, 5, 120, 30));
        cafe.seatGuest(2, now, "Второй");
        assertEquals(50, cafe.getCurrentPrice(1, now.plusSeconds(600)).orElseThrow());
        assertEquals(100, cafe.getCurrentPrice(2, now.plusSeconds(600)).orElseThrow());
        assertEquals(150, cafe.getTotalCurrentPrice(now.plusSeconds(600)));
        assertEquals(50, cafe.finishVisit(1, now.plusSeconds(600)).orElseThrow().totalRubles());
    }

    /** Неверные настройки не применяются даже частично. */
    @Test
    void invalidSettingsDoNotPartiallyChangeTariff() {
        Anticafe cafe = new Anticafe();
        assertFalse(cafe.configure(10, -1, 720, 120, 30));
        assertEquals(5, cafe.getTariff().pricePerMinute());
        assertFalse(cafe.configure(Integer.MAX_VALUE, 800, 720, 120, 30));
        assertTrue(cafe.configure(10, 900, 600, 90, 20));
        assertEquals(400, cafe.getReservationPrepayment());
    }

    /** Статистика учитывает завершённые визиты и все столики с равным максимумом. */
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
        assertEquals(List.of(1, 2), cafe.getMostPopularTables());
        assertEquals(List.of(2), cafe.getMostProfitableTables());
        assertTrue(cafe.isTableFree(1));
        assertTrue(cafe.finishVisit(1, now.plusSeconds(1300)).isEmpty());
    }

    /** Цена активного и завершённого визита учитывает внесённую предоплату. */
    @Test
    void reservationPrepaymentIsIncludedInDisplayedAndFinalPrice() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(3600);
        Reservation reservation = cafe.createReservation(1, "Гость", start, now).orElseThrow();
        assertTrue(cafe.seatByReservation(1, "Гость", start, start));
        assertEquals(reservation.prepayment(), cafe.getCurrentPrice(1, start).orElseThrow());
        assertEquals(reservation.prepayment(), cafe.finishVisit(1, start).orElseThrow().totalRubles());
        assertEquals(reservation.prepayment(), cafe.getTotalRevenue());
    }

    /** Возврат предоплаты проверяется на точной границе срока. */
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

    /** Пересекающиеся брони отклоняются, а просроченная предоплата учитывается один раз. */
    @Test
    void reservationsRejectDuplicatesAndExpireOnlyOnce() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(3600);
        assertTrue(cafe.createReservation(1, "Первый", start, now).isPresent());
        assertTrue(cafe.createReservation(1, "Второй", start, now).isEmpty());
        assertEquals(0, cafe.cleanupExpiredReservations(start.plusSeconds(1800)));
        assertEquals(1, cafe.cleanupExpiredReservations(start.plusSeconds(1801)));
        assertEquals(0, cafe.cleanupExpiredReservations(start.plusSeconds(1802)));
        assertEquals(300, cafe.getTotalRevenue());
    }

    /** Бронь сохраняет тариф и условия после их изменения в настройках. */
    @Test
    void reservationKeepsTariffAndBookingTermsAfterReconfiguration() {
        Anticafe cafe = new Anticafe();
        Instant start = now.plusSeconds(4 * 3600);
        Reservation original = cafe.createReservation(1, " Гость ", start, now).orElseThrow();
        cafe.createReservation(2, "Отмена", start, now).orElseThrow();
        assertTrue(cafe.configure(20, 100, 60, 240, 0));
        assertEquals(original, cafe.findReservation(1, " Гость ", start).orElseThrow());
        assertEquals(new Tariff(5, 800, 720), original.tariff());
        assertEquals(300, original.prepayment());
        assertEquals(CancellationResult.REFUNDED,
                cafe.cancelReservation(2, "Отмена", start, start.minusSeconds(7201)));
        Instant arrival = start.plusSeconds(1800);
        assertTrue(cafe.seatByReservation(1, "Гость", start, arrival));
        assertTrue(cafe.findReservation(1, "Гость", start).isEmpty());
        Instant end = arrival.plusSeconds(721 * 60);
        assertEquals(805, cafe.getCurrentPrice(1, end).orElseThrow());
        assertEquals(805, cafe.finishVisit(1, end).orElseThrow().totalRubles());
    }

    /** Отсутствующий результат отличается от нуля, а пустые списки можно использовать без проверок на null. */
    @Test
    void missingResultsAreDistinctFromZeroAndEmptyCollectionsAreUsable() {
        Anticafe cafe = new Anticafe();
        assertTrue(cafe.findReservation(1, "Нет брони", now).isEmpty());
        assertTrue(cafe.findReservation(1, null, null).isEmpty());
        assertEquals(List.of(), cafe.getTableReservations(0));
        assertEquals(List.of(), cafe.getTableReservations(1));
        assertEquals(List.of(), cafe.getMostProfitableTables());
        assertTrue(cafe.getGuestName(1).isEmpty());
        assertTrue(cafe.getCurrentMinutes(1, now).isEmpty());
        assertTrue(cafe.getCurrentPrice(0, now).isEmpty());
        assertTrue(cafe.getTableVisitCount(0).isEmpty());
        assertTrue(cafe.getTableRevenue(0).isEmpty());
        assertEquals(0, cafe.getTableVisitCount(1).orElseThrow());
        assertEquals(0, cafe.getTableRevenue(1).orElseThrow());
        assertEquals(0, cafe.getTotalCurrentPrice(now));
        assertEquals(CancellationResult.NOT_FOUND, cafe.cancelReservation(1, "Нет брони", now, now));
        assertEquals(CancellationResult.INVALID_REQUEST, cafe.cancelReservation(1, null, now, now));
        assertTrue(cafe.seatGuest(1, now, "Гость"));
        assertEquals(0, cafe.getCurrentPrice(1, now).orElseThrow());
    }

    /** Список броней отсортирован и не меняется после выдачи; совпадающие границы считаются пересечением. */
    @Test
    void tableReservationsAreSortedSnapshotsWithInclusiveOverlapBoundaries() {
        Anticafe cafe = new Anticafe();
        Instant firstStart = now.plusSeconds(3600);
        Instant laterStart = firstStart.plusSeconds(1801);
        Reservation later = cafe.createReservation(1, "Позднее", laterStart, now).orElseThrow();
        assertTrue(cafe.createReservation(1, "Пересечение", firstStart.plusSeconds(1), now).isEmpty());
        Reservation first = cafe.createReservation(1, "Раньше", firstStart, now).orElseThrow();
        List<Reservation> snapshot = cafe.getTableReservations(1);
        assertEquals(List.of(first, later), snapshot);
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertTrue(cafe.seatByReservation(1, first.guestName(), firstStart, firstStart));
        assertEquals(List.of(first, later), snapshot);
        assertEquals(List.of(later), cafe.getTableReservations(1));
    }

    /** Архив восстанавливает визиты и удержанные предоплаты. */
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
    void fullStateRoundTripPreservesCapturedTermsAndReplacesLiveState(@TempDir Path directory) throws Exception {
        Anticafe source = new Anticafe();
        Instant start = now.plusSeconds(14400).plusNanos(123456);
        source.seatGuest(1, now, "Обычный ' SQL");
        source.seatGuest(10, now, "Завершённый");
        source.finishVisit(10, now.plusSeconds(600));
        Reservation seated = source.createReservation(2, "По брони", start, now).orElseThrow();
        source.seatByReservation(2, seated.guestName(), start, start.plusNanos(42));
        Reservation future = source.createReservation(3, "Будущий", start.plusSeconds(7200), now).orElseThrow();
        source.createReservation(4, "Удержание", start, now);
        source.cancelReservation(4, "Удержание", start, start);
        assertTrue(source.configure(13, 901, 61, 17, 9));
        Reservation newer = source.createReservation(3, "Новый", start.plusSeconds(18000), now).orElseThrow();
        String file = directory.resolve("full.db").toString();
        source.saveArchive(file);
        Anticafe restored = new Anticafe();
        restored.seatGuest(9, now, "Удалить");
        restored.createReservation(8, "Удалить", start, now);
        restored.loadArchive(file);
        assertTrue(restored.isTableFree(9));
        assertTrue(restored.getTableReservations(8).isEmpty());
        assertEquals(source.getTariff(), restored.getTariff());
        assertEquals(17, restored.getRefundNoticeMinutes());
        assertEquals(9, restored.getLateArrivalMinutes());
        assertEquals(350, restored.getTotalRevenue());
        assertEquals(List.of(future, newer), restored.getTableReservations(3));
        assertEquals("Обычный ' SQL", restored.getGuestName(1).orElseThrow());
        assertEquals(0, restored.getCurrentMinutes(2, start.plusSeconds(60)).orElseThrow());
        assertEquals(300, restored.getCurrentPrice(2, start.plusSeconds(60)).orElseThrow());
        assertEquals(5, restored.getCurrentPrice(1, now.plusSeconds(60)).orElseThrow());
        assertTrue(restored.seatByReservation(3, future.guestName(), future.startTime(), future.arrivalDeadline()));
        assertEquals(300, restored.finishVisit(3, future.arrivalDeadline()).orElseThrow().totalRubles());
        assertEquals(CancellationResult.REFUNDED, restored.cancelReservation(3, newer.guestName(), newer.startTime(), newer.refundDeadline().minusNanos(1)));
        restored.loadArchive(file);
        assertEquals(List.of(future, newer), restored.getTableReservations(3));
        assertEquals(350, restored.getTotalRevenue());
    }

    @Test
    void corruptLoadIsAtomicAndDoesNotModifyArchive(@TempDir Path directory) throws Exception {
        Anticafe cafe = new Anticafe();
        cafe.configure(7, 90, 20, 10, 3);
        cafe.seatGuest(1, now, "Остаётся");
        Reservation reservation = cafe.createReservation(2, "Остаётся", now.plusSeconds(3600), now).orElseThrow();
        String file = directory.resolve("broken.db").toString();
        cafe.saveArchive(file);
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             java.sql.Statement sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE reservations SET start_time = 'broken'");
        }
        byte[] before = java.nio.file.Files.readAllBytes(Path.of(file));
        assertThrows(java.io.IOException.class, () -> cafe.loadArchive(file));
        assertEquals("Остаётся", cafe.getGuestName(1).orElseThrow());
        assertEquals(List.of(reservation), cafe.getTableReservations(2));
        assertEquals(new Tariff(7, 90, 20), cafe.getTariff());
        assertEquals(10, cafe.getRefundNoticeMinutes());
        assertArrayEquals(before, java.nio.file.Files.readAllBytes(Path.of(file)));
        Path missing = directory.resolve("missing.db");
        assertThrows(java.io.IOException.class, () -> cafe.loadArchive(missing.toString()));
        assertFalse(java.nio.file.Files.exists(missing));
    }

    @Test
    void legacyArchivesLoadWithoutMigrationAndUseExplicitDefaults(@TempDir Path directory) throws Exception {
        for (boolean metadata : List.of(false, true)) {
            String file = directory.resolve("legacy-" + metadata + ".db").toString();
            try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
                 java.sql.Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE visits (id INTEGER PRIMARY KEY, table_num INTEGER, minutes INTEGER, rubles INTEGER, guest_name TEXT)");
                sql.execute("INSERT INTO visits VALUES (1, 1, 10, 50, 'Гость')");
                if (metadata) {
                    sql.execute("CREATE TABLE archive_metadata (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
                    sql.execute("INSERT INTO archive_metadata VALUES ('retained', 300)");
                }
            }
            byte[] before = java.nio.file.Files.readAllBytes(Path.of(file));
            Anticafe cafe = new Anticafe();
            cafe.configure(10, 100, 60, 5, 1);
            cafe.seatGuest(1, now, "Удалить");
            cafe.createReservation(2, "Удалить", now.plusSeconds(3600), now);
            cafe.loadArchive(file);
            assertEquals(metadata ? 350 : 50, cafe.getTotalRevenue());
            assertTrue(cafe.isTableFree(1));
            assertTrue(cafe.getTableReservations(2).isEmpty());
            assertEquals(new Tariff(5, 800, 720), cafe.getTariff());
            assertEquals(120, cafe.getRefundNoticeMinutes());
            assertEquals(30, cafe.getLateArrivalMinutes());
            assertArrayEquals(before, java.nio.file.Files.readAllBytes(Path.of(file)));
            cafe.saveArchive(file);
            cafe.loadArchive(file);
            assertEquals(metadata ? 350 : 50, cafe.getTotalRevenue());
        }
    }

    @Test
    void failedFullSaveRollsBackEveryTable(@TempDir Path directory) throws Exception {
        Anticafe cafe = new Anticafe();
        cafe.seatGuest(1, now, "Первый");
        Reservation reservation = cafe.createReservation(2, "Бронь", now.plusSeconds(3600), now).orElseThrow();
        String file = directory.resolve("rollback.db").toString();
        cafe.saveArchive(file);
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             java.sql.Statement sql = connection.createStatement()) {
            sql.execute("CREATE TRIGGER reject_settings BEFORE INSERT ON settings BEGIN SELECT RAISE(ABORT, 'test failure'); END");
        }
        cafe.finishVisit(1, now.plusSeconds(600));
        cafe.configure(7, 100, 60, 1, 1);
        assertThrows(java.io.IOException.class, () -> cafe.saveArchive(file));
        Anticafe restored = new Anticafe();
        restored.loadArchive(file);
        assertFalse(restored.isTableFree(1));
        assertEquals(0, restored.getVisitCount());
        assertEquals(List.of(reservation), restored.getTableReservations(2));
        assertEquals(new Tariff(5, 800, 720), restored.getTariff());
    }

    /** Ошибка сохранения не уничтожает предыдущий архив. */
    @Test
    void failedSavePreservesPreviousArchive(@TempDir Path directory) throws Exception {
        VisitStorage storage = new VisitStorage();
        String file = directory.resolve("archive.db").toString();
        List<Visit> valid = List.of(new Visit(1, 10, 50, "Гость"));
        storage.save(valid, file);
        List<Visit> invalid = List.of(new Visit(2, 20, 100, null));
        assertThrows(java.io.IOException.class, () -> storage.save(invalid, file));
        assertEquals(1, storage.load(file).size());
        assertEquals("Гость", storage.load(file).get(0).guestName());
    }
}
