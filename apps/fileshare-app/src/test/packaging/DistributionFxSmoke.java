import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Checks that the packaged JavaFX classes and native libraries can open a window. */
public class DistributionFxSmoke {
    public static void main(String[] args) throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                Platform.setImplicitExit(false);
                Stage stage = new Stage();
                stage.setScene(new Scene(new StackPane(new Button("Distribution smoke test")), 240, 100));
                stage.show();
                stage.close();
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                finished.countDown();
            }
        });
        try {
            if (!finished.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("JavaFX window did not start in time");
            }
            if (failure.get() != null) {
                throw new IllegalStateException("JavaFX window could not start", failure.get());
            }
        } finally {
            Platform.exit();
        }
    }
}
