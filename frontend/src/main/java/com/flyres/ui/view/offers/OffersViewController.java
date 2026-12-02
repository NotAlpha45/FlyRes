package com.flyres.ui.view.offers;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.domain.promotion.Promotion;
import com.flyres.ui.component.OfferCard;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import com.flyres.ui.view.search.FlightSearchViewController;
import java.util.List;
import javafx.fxml.FXML;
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
                offers.forEach(promotion -> offersList.getChildren().add(OfferCard.create(promotion, this::findFlights)));
            }
        } catch (AccessDeniedException e) {
            Toasts.error(offersList, e.getMessage());
        }
    }

    private void findFlights(Promotion promotion) {
        FlightSearchViewController search = context.router().goTo(ViewId.FLIGHT_SEARCH);
        search.searchForPromotion(promotion);
    }
}
