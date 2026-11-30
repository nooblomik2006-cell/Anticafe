import java.time.Instant;

/** Неизменяемая бронь с тарифом и правилами, действовавшими при её создании. */
public class Reservation {
    private final int tableNum;
    private final String guestName;
    private final Instant startTime;
    private final int prepayment;
    private final int PPM;
    private final int fallCost;
    private final int minFallTime;
    private final int minFreeBack;
    private final int rezervFallMin;


    /** Сохраняет данные брони; проверку входных значений выполняет Anticafe. */
    public Reservation(int tableNum, String guestName,
                       Instant startTime, int prepayment,
                       int PPM, int fallCost, int minFallTime,
                       int minFreeBack, int rezervFallMin) {
        this.tableNum = tableNum;
        this.guestName = guestName;
        this.startTime = startTime;
        this.prepayment = prepayment;
        this.PPM = PPM;
        this.fallCost = fallCost;
        this.minFallTime = minFallTime;
        this.minFreeBack = minFreeBack;
        this.rezervFallMin = rezervFallMin;
    }

    /** Возвращает номер забронированного столика. */
    public int getTableNum() {
        return tableNum;
    }

    /** Возвращает имя владельца брони. */
    public String getGuestName() {
        return guestName;
    }

    /** Возвращает момент начала брони. */
    public Instant getStartTime() {
        return startTime;
    }

    /** Возвращает сумму предоплаты в рублях. */
    public int getPrepayment() {
        return prepayment;
    }

    /** Возвращает цену минуты на момент бронирования. */
    public int getPPM() {
        return PPM;
    }

    /** Возвращает максимальную цену расчётного цикла. */
    public int getFallCost() {
        return fallCost;
    }

    /** Возвращает длительность расчётного цикла в минутах. */
    public int getMinFallTime() {
        return minFallTime;
    }

    /** Возвращает границу бесплатной отмены в минутах до начала. */
    public int getMinFreeBack() {
        return minFreeBack;
    }

    /** Возвращает допустимое опоздание в минутах. */
    public int getRezervFallMin() {
        return rezervFallMin;
    }

    /** Проверяет превышение допустимого опоздания; на самой границе бронь действует.
     * @throws IllegalArgumentException если время проверки не задано
     */
    public boolean isExpired(Instant currentTime){
        if(currentTime == null){
            throw new IllegalArgumentException("Не задано время проверки");
        }
        Instant deadline = startTime.plusSeconds(rezervFallMin * 60L);
        return currentTime.isAfter(deadline);
    }
}
