/** Неизменяемые параметры поминутной оплаты и расчётного цикла.
 * @param pricePerMinute цена минуты в рублях
 * @param cyclePriceCap верхний предел стоимости цикла в рублях
 * @param cycleMinutes длительность цикла в минутах
 */
public record Tariff(int pricePerMinute, int cyclePriceCap, int cycleMinutes) {
    /** Проверяет параметры тарифа.
     * @param pricePerMinute цена минуты в рублях
     * @param cyclePriceCap верхний предел стоимости цикла в рублях
     * @param cycleMinutes длительность цикла в минутах
     * @throws IllegalArgumentException если любой параметр неположителен
     */
    public Tariff {
        if (pricePerMinute <= 0 || cyclePriceCap <= 0 || cycleMinutes <= 0) {
            throw new IllegalArgumentException("Параметры тарифа должны быть положительными");
        }
    }

    /** Складывает стоимость полных циклов и поминутную цену остатка, ограниченную пределом цикла.
     * @param durationMinutes число полных минут визита
     * @return стоимость в рублях
     * @throws IllegalArgumentException при отрицательной длительности
     */
    public long calculatePrice(int durationMinutes) {
        if (durationMinutes < 0) {
            throw new IllegalArgumentException("Длительность визита не может быть отрицательной");
        }
        int cycles = durationMinutes / cycleMinutes;
        int remainingMinutes = durationMinutes % cycleMinutes;
        long fullCyclePrice = Math.min((long) cycleMinutes * pricePerMinute, cyclePriceCap);
        return cycles * fullCyclePrice
                + Math.min((long) remainingMinutes * pricePerMinute, cyclePriceCap);
    }
}
