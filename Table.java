import java.time.Duration;
import java.time.Instant;

/** Столик с активным визитом и тарифом, зафиксированным при посадке. */
public class Table {
    private final int number;
    private Instant startTime;
    private String guestName;
    private int PPM;
    private int fallCost;
    private int minFallTime;
    private int prepayment;

    /** Создаёт столик с указанным номером. */
    public Table(int num) {
        this.number = num;
    }

    /** Возвращает номер столика. */
    public int getNumber() {
        return number;
    }

    /** Возвращает имя гостя текущего визита. */
    public String getGuestName() {
        return guestName;
    }

    /** Возвращает предел стоимости цикла текущего визита. */
    public int getFallCost() {
        return fallCost;
    }

    /** Возвращает цену минуты, зафиксированную при посадке. */
    public int getPPM() {
        return PPM;
    }

    /** Возвращает длительность расчётного цикла. */
    public int getMinFallTime() {
        return minFallTime;
    }

    /** Возвращает предоплату текущего визита. */
    public int getPrepayment() {
        return prepayment;
    }

    /** Проверяет отсутствие активного визита. */
    public boolean isFree() {
        return startTime == null;
    }

    /** Считает полные минуты по точной длительности; неверное время даёт -1. */
    public int timeCount(Instant endTime) {
        if (isFree() || endTime == null || endTime.isBefore(startTime)) {
            return -1;
        }
        Duration duration = Duration.between(startTime, endTime);
        long minutes = duration.toMinutes();
        return Math.toIntExact(minutes);
    }

    /** Занимает свободный столик и сохраняет тариф; неверные данные дают false. */
    public boolean occupy(String guestName, Instant startTime, int PPM,
                          int fallCost, int minFallTime, int prepayment) {
        if (!isFree() || startTime == null || guestName == null
                || guestName.trim().isEmpty() || PPM <= 0 || fallCost <= 0
                || minFallTime <= 0 || prepayment < 0) {
            return false;
        }
        this.startTime = startTime;
        this.guestName = guestName.trim();
        this.fallCost = fallCost;
        this.PPM = PPM;
        this.minFallTime = minFallTime;
        this.prepayment = prepayment;
        return true;
    }

    /** Освобождает столик после проверки времени и возвращает длительность визита. */
    public int setTableFree(Instant endTime) {
        int minutes = timeCount(endTime);
        if (minutes < 0) {
            return -1;
        }
        startTime = null;
        guestName = null;
        prepayment = 0;
        return minutes;
    }
}
