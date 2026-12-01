package com.flyres.ui.view.offers;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.domain.promotion.Promotion;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import com.flyres.ui.view.search.FlightSearchViewController;
import java.util.List;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** The customer's saved set of delivered offers for the current month. */
public class OffersViewController {
    @FXML private VBox offersList;

    private final ViewContext context;

    public OffersViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        try {
            List<Promotion> offers = context.backend().promotions()
                    .listMyPromotions(context.session().requireUser());
            if (offers.isEmpty()) {
                Label empty = new Label("No offers this month.");
                empty.getStyleClass().add("empty-state");
                offersList.getChildren().add(empty);
            } else {
                offers.forEach(promotion -> offersList.getChildren().add(card(promotion)));
            }
        } catch (AccessDeniedException e) {
            Toasts.error(offersList, e.getMessage());
        }
    }

    private VBox card(Promotion promotion) {
        VBox card = new VBox(8);
        card.getStyleClass().addAll("card", "offer-card");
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
            FlightSearchViewController search = context.router().goTo(ViewId.FLIGHT_SEARCH);
            search.searchForPromotion(promotion);
        });
        card.getChildren().addAll(title, description, rule, findFlights);
        return card;
    }
}
