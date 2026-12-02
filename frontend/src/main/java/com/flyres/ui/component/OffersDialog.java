package com.flyres.ui.component;

import com.flyres.domain.promotion.Promotion;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;

/** Modal "This month's offers" dialog shown once, at a customer's first login of the month. */
public final class OffersDialog {
    private OffersDialog() {
    }

    /** Shows the offers; if the customer picks "Find flights" on one, {@code onFindFlights} runs after it closes. */
    public static void show(Node owner, List<Promotion> offers, Consumer<Promotion> onFindFlights) {
        Dialog<Promotion> dialog = new Dialog<>();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("This month's offers");
        dialog.setHeaderText("This month's offers");

        VBox cards = new VBox();
        cards.getStyleClass().add("offer-cards");
        for (Promotion promotion : offers) {
            // "Find flights" closes the dialog with that promotion as its result.
            cards.getChildren().add(OfferCard.create(promotion, chosen -> {
                dialog.setResult(chosen);
                dialog.close();
            }));
        }
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(400);

        ButtonType gotIt = new ButtonType("Got it", ButtonType.OK.getButtonData());
        DialogPane pane = dialog.getDialogPane();
        pane.setContent(scroll);
        pane.getButtonTypes().setAll(gotIt);
        dialog.setResultConverter(button -> null);
        pane.setPrefWidth(620);
        pane.getStylesheets().setAll(owner.getScene().getStylesheets());
        dialog.showAndWait().ifPresent(onFindFlights);
    }
}
