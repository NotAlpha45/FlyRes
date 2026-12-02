package com.flyres.ui.component;

import com.flyres.domain.promotion.Promotion;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** One promotion as a card: title, description, its discount rule if any, and "Find flights" for a route offer. */
public final class OfferCard {
    private OfferCard() {
    }

    /** Builds the card; {@code onFindFlights} runs when the customer asks for flights on the offer's route. */
    public static VBox create(Promotion promotion, Consumer<Promotion> onFindFlights) {
        VBox card = new VBox();
        card.getStyleClass().add("offer-card");
        Label title = new Label(promotion.getTitle());
        title.getStyleClass().add("offer-title");
        Label description = new Label(promotion.getDescription());
        description.getStyleClass().add("offer-description");
        description.setWrapText(true);
        card.getChildren().addAll(title, description);
        if (promotion.getDiscountPercent() > 0) {
            Label rule = new Label(ruleText(promotion));
            rule.getStyleClass().add("offer-rule");
            card.getChildren().add(rule);
        }
        if (promotion.getOriginCode() != null) {
            Button findFlights = new Button("Find flights");
            findFlights.setOnAction(event -> onFindFlights.accept(promotion));
            card.getChildren().add(findFlights);
        }
        return card;
    }

    /** "15% off YYC ↔ YVR", "10% off any flight", or "News" for a promotion without a discount. */
    public static String ruleText(Promotion promotion) {
        if (promotion.getDiscountPercent() <= 0) {
            return "News";
        }
        return promotion.getDiscountPercent() + "% off " + (promotion.getOriginCode() == null
                ? "any flight"
                : promotion.getOriginCode() + " ↔ " + promotion.getDestinationCode());
    }
}
