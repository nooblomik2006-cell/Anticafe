import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Управляет бронями и учитывает предоплаты несостоявшихся визитов. */
final class ReservationBook {
    private static final Logger LOGGER = LogManager.getLogger(ReservationBook.class);
    private final List<Reservation> reservations = new ArrayList<>();
    private long retainedPrepayments;

    /** Возвращает накопленную сумму предоплат за несостоявшиеся брони. */
    long retainedPrepayments() {
        return retainedPrepayments;
    }

    /** Восстанавливает сумму удержаний из архива без изменения активных броней. */
    void restoreRetainedPrepayments(long amount) {
        retainedPrepayments = amount;
    }

    /** Возвращает снимок всех броней. */
    List<Reservation> snapshot() {
        return List.copyOf(reservations);
    }

    /** Восстанавливает предварительно проверенные брони и удержания. */
    void restore(List<Reservation> loaded, long retained) {
        reservations.clear();
        reservations.addAll(loaded);
        retainedPrepayments = retained;
    }

    /** Ищет бронь по столику, нормализованному имени и точному времени начала. */
    Optional<Reservation> findReservation(int tableNumber, String guestName, Instant startTime) {
        if (guestName == null || startTime == null) {
            return Optional.empty();
        }
        String trimmedName = guestName.trim();
        return reservations.stream()
                .filter(reservation -> reservation.tableNumber() == tableNumber)
                .filter(reservation -> reservation.guestName().equals(trimmedName))
                .filter(reservation -> reservation.startTime().equals(startTime))
                .findFirst();
    }

    /** Добавляет бронь, если она начинается в будущем и не пересекается с другими на столике. */
    Optional<Reservation> createReservation(int tableNumber, String guestName,
                                            Instant startTime, Instant currentTime, Tariff tariff,
                                            int refundNoticeMinutes, int lateArrivalMinutes, int prepayment) {
        if (guestName == null || guestName.trim().isEmpty()) {
            return Optional.empty();
        }

        if (startTime == null || currentTime == null) {
            return Optional.empty();
        }

        if (!startTime.isAfter(currentTime)) {
            return Optional.empty();
        }

        String trimmedName = guestName.trim();
        boolean conflict = reservations.stream()
                .filter(reservation -> reservation.tableNumber() == tableNumber)
                .anyMatch(reservation -> overlapsReservation(reservation, startTime, lateArrivalMinutes));
        if (conflict) {
            return Optional.empty();
        }

        Reservation reservation = new Reservation(
                tableNumber,
                trimmedName,
                startTime,
                prepayment,
                tariff,
                refundNoticeMinutes,
                lateArrivalMinutes
        );

        reservations.add(reservation);
        LOGGER.info("Reservation created: table {}, start {}", tableNumber, startTime);
        return Optional.of(reservation);
    }

    /** Проверяет пересечение периодов ожидания, включая совпадение их границ. */
    private boolean overlapsReservation(Reservation reservation, Instant startTime, int lateArrivalMinutes) {
        Instant existingEnd = reservation.arrivalDeadline();
        Instant newEnd = startTime.plusSeconds(lateArrivalMinutes * 60L);
        boolean startsAfterExisting = startTime.isAfter(existingEnd);
        boolean endsBeforeExisting = newEnd.isBefore(reservation.startTime());
        return !startsAfterExisting && !endsBeforeExisting;
    }

    /** Удаляет найденную бронь и удерживает предоплату на границе срока возврата или после неё. */
    CancellationResult cancelReservation(
            int tableNumber,
            String guestName,
            Instant startTime,
            Instant currentTime) {
        if (guestName == null || guestName.trim().isEmpty() || startTime == null || currentTime == null) {
            return CancellationResult.INVALID_REQUEST;
        }
        Optional<Reservation> match = findReservation(tableNumber, guestName, startTime);

        if (match.isEmpty()) {
            return CancellationResult.NOT_FOUND;
        }
        Reservation reservation = match.get();
        Instant refundDeadline = reservation.refundDeadline();
        if (!currentTime.isBefore(refundDeadline)) {
            retainedPrepayments = Math.addExact(retainedPrepayments, reservation.prepayment());
            reservations.remove(reservation);
            return CancellationResult.NOT_REFUNDED;
        }

        reservations.remove(reservation);
        return CancellationResult.REFUNDED;
    }

    /** После успешной посадки удаляет бронь, а при занятом столике оставляет её в книге. */
    boolean seatByReservation(Table table, int tableNumber, String guestName,
                              Instant startTime, Instant currentTime) {
        if (currentTime == null || startTime == null
                || guestName == null || guestName.trim().isEmpty()) {
            return false;
        }

        Optional<Reservation> match = findReservation(tableNumber, guestName, startTime);
        if (match.isEmpty()) {
            return false;
        }

        Reservation reservation = match.get();
        if (reservation.isExpired(currentTime)) {
            retainedPrepayments = Math.addExact(retainedPrepayments, reservation.prepayment());
            reservations.remove(reservation);
            return false;
        }

        boolean seated = table.occupy(reservation.guestName(), currentTime,
                reservation.tariff(), reservation.prepayment());

        if (!seated) {
            return false;
        }

        reservations.remove(reservation);
        return true;
    }

    /** Удаляет просроченные брони и переносит их предоплаты в выручку ровно один раз. */
    int cleanupExpiredReservations(Instant currentTime) {
        if (currentTime == null) {
            return 0;
        }
        List<Reservation> expired = reservations.stream()
                .filter(reservation -> reservation.isExpired(currentTime))
                .toList();
        long retained = expired.stream()
                .mapToLong(Reservation::prepayment)
                .sum();
        retainedPrepayments = Math.addExact(retainedPrepayments, retained);
        reservations.removeAll(expired);
        if (!expired.isEmpty()) {
            LOGGER.info("Expired reservations removed: {}", expired.size());
        }
        return expired.size();
    }

    /** Возвращает неизменяемый снимок броней столика, отсортированный по началу. */
    List<Reservation> getTableReservations(int tableNumber) {
        return reservations.stream()
                .filter(reservation -> reservation.tableNumber() == tableNumber)
                .sorted(Comparator.comparing(Reservation::startTime))
                .toList();
    }

}
