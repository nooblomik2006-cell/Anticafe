import java.time.Instant;

/** Бронь с зафиксированными тарифом, предоплатой и сроками.
 * @param tableNumber номер столика от 1 до 10
 * @param guestName имя гостя
 * @param startTime момент начала визита или брони
 * @param prepayment предоплата в рублях
 * @param tariff тариф, действующий для этой брони
 * @param refundNoticeMinutes срок для возврата предоплаты в минутах
 * @param lateArrivalMinutes допустимое опоздание в минутах
 */
public record Reservation(int tableNumber, String guestName, Instant startTime, int prepayment,
                          Tariff tariff, int refundNoticeMinutes, int lateArrivalMinutes) {
    /** Возвращает последний допустимый момент посадки. */
    Instant arrivalDeadline() {
        return startTime.plusSeconds(lateArrivalMinutes * 60L);
    }

    /** Возвращает момент, начиная с которого возврат невозможен. */
    Instant refundDeadline() {
        return startTime.minusSeconds(refundNoticeMinutes * 60L);
    }

    /** Проверяет, прошёл ли последний допустимый момент посадки; на самой границе бронь действует.
     * @param currentTime момент выполнения операции
     * @return истёк ли срок посадки
     * @throws IllegalArgumentException если не задан момент проверки
     */
    public boolean isExpired(Instant currentTime) {
        if (currentTime == null) {
            throw new IllegalArgumentException("Не задано время проверки");
        }
        return currentTime.isAfter(arrivalDeadline());
    }
}
