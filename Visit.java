/** Запись о завершённом визите и его полной оплате.
 * @param tableNumber номер столика от 1 до 10
 * @param durationMinutes число полных минут визита
 * @param totalRubles полная стоимость визита в рублях
 * @param guestName имя гостя
 */
public record Visit(int tableNumber, int durationMinutes, long totalRubles, String guestName) {
}
