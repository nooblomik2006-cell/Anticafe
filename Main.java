import java.time.Instant;

import javafx.application.Application;

/** Точка входа, позволяющая запускать JavaFX из обычного исполняемого JAR. */
public final class Main {
    private Main() {
    }
    /** Запускает интерфейс или выполняет консольную самопроверку.
     * @param args аргументы JavaFX или единственный аргумент {@code --check}
     */
    public static void main(String[] args) {
        if (args.length == 1 && "--check".equals(args[0])) {
            Anticafe cafe = new Anticafe();
            Instant start = Instant.EPOCH;
            if (!cafe.seatGuest(1, start, "Smoke test")
                    || cafe.finishVisit(1, start.plusSeconds(721 * 60L)).orElseThrow().totalRubles() != 805) {
                throw new IllegalStateException("Anticafe self-check failed");
            }
            System.out.println("Anticafe self-check OK: 721 min = 805 RUB");
            return;
        }
        Application.launch(App.class, args);
    }
}
