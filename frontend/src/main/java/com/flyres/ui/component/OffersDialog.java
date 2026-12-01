package com.flyres.ui.component;

import com.flyres.domain.promotion.Promotion;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;

/** Modal cards shown to a customer when this month's offers are delivered. */
public final class OffersDialog {
    private OffersDialog() {
    }

    public static void show(Node owner, List<Promotion> offers, Consumer<Promotion> onFindFlights) {
        Dialog<Promotion> dialog = new Dialog<>();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("This month's offers");
        dialog.setHeaderText("This month's offers");

        VBox cards = new VBox(12);
        cards.getStyleClass().add("offer-cards");
        for (Promotion promotion : offers) {
            VBox card = new VBox(6);
            card.getStyleClass().add("offer-card");
            Label title = new Label(promotion.getTitle());
            title.getStyleClass().add("offer-title");
            Label description = new Label(promotion.getDescription());
            description.getStyleClass().add("offer-description");
            description.setWrapText(true);
            Label rule = new Label(promotion.getDiscountPercent() + "% off"
                    + (promotion.getOriginCode() == null ? " eligible flights"
                    : " " + promotion.getOriginCode() + " ↔ " + promotion.getDestinationCode()));
            rule.getStyleClass().add("offer-title");
            Button findFlights = new Button("Find flights");
            findFlights.setOnAction(event -> {
                dialog.setResult(promotion);
                dialog.close();
            });
            card.getChildren().addAll(title, description, rule, findFlights);
            cards.getChildren().add(card);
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
