import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/** Хранит состояние одного столика. */
final class Table {
    /** Данные активного визита, включая тариф на момент посадки и предоплату. */
    record ActiveVisit(String guestName, Instant startTime, Tariff tariff, int prepayment) {
    }

    private final int number;
    private Optional<ActiveVisit> activeVisit = Optional.empty();

    /** Создаёт свободный столик с указанным номером. */
    Table(int number) {
        this.number = number;
    }

    /** Возвращает неизменяемое состояние визита для архива. */
    Optional<ActiveVisit> snapshot() {
        return activeVisit;
    }

    /** Проверяет отсутствие активного визита. */
    boolean isFree() {
        return activeVisit.isEmpty();
    }

    /** Возвращает имя активного гостя, если столик занят. */
    Optional<String> guestName() {
        return activeVisit.map(ActiveVisit::guestName);
    }

    /** Фиксирует время, тариф и предоплату при посадке на свободный столик. */
    boolean occupy(String guestName, Instant startTime, Tariff tariff, int prepayment) {
        if (!isFree() || startTime == null || guestName == null || guestName.trim().isEmpty()) {
            return false;
        }
        activeVisit = Optional.of(new ActiveVisit(guestName.trim(), startTime, tariff, prepayment));
        return true;
    }

    /** Считает полные минуты после посадки, если момент расчёта допустим. */
    OptionalInt currentMinutes(Instant currentTime) {
        if (activeVisit.isEmpty() || currentTime == null || currentTime.isBefore(activeVisit.get().startTime())) {
            return OptionalInt.empty();
        }
        Instant startTime = activeVisit.get().startTime();
        long elapsedMinutes = Duration.between(startTime, currentTime).toMinutes();
        return elapsedMinutes > Integer.MAX_VALUE ? OptionalInt.empty() : OptionalInt.of((int) elapsedMinutes);
    }

    /** Считает текущую цену без освобождения столика. */
    OptionalLong currentPrice(Instant currentTime) {
        OptionalInt minutes = currentMinutes(currentTime);
        if (minutes.isEmpty()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(price(minutes.getAsInt()));
    }

    /** Формирует запись об оплате и освобождает столик только после успешного расчёта. */
    Optional<Visit> finishVisit(Instant endTime) {
        OptionalInt minutes = currentMinutes(endTime);
        if (minutes.isEmpty()) {
            return Optional.empty();
        }
        int durationMinutes = minutes.getAsInt();
        Visit visit = new Visit(number, durationMinutes, price(durationMinutes), activeVisit.get().guestName());
        activeVisit = Optional.empty();
        return Optional.of(visit);
    }

    /** Возвращает большую из расчётной цены и внесённой предоплаты. */
    private long price(int minutes) {
        ActiveVisit visit = activeVisit.orElseThrow();
        return Math.max(visit.prepayment(), visit.tariff().calculatePrice(minutes));
    }
}
