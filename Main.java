import javafx.application.Application;

/** Точка входа, позволяющая запускать JavaFX из обычного исполняемого JAR. */
public class Main {
    /** Запускает графическое приложение с аргументами командной строки. */
    public static void main(String[] args) {
        Application.launch(App.class, args);
    }
}
