package com.flyres.ui.view.booking;

import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.control.PaymentController;
import com.flyres.control.FlightSearchController;
import com.flyres.domain.booking.BookingConfirmation;
import com.flyres.domain.booking.BookingRequest;
import com.flyres.domain.booking.PaymentDetails;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.SearchCriteria;
import com.flyres.domain.flight.Seat;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.user.Customer;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.PaymentForm;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import com.flyres.ui.view.search.FlightDetailsViewController;
import com.flyres.ui.view.search.FlightSearchViewController;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

/** Payment form and trip summary for the chosen seat. */
public final class PaymentViewController {

    @FXML
    private Label flightLabel;
    @FXML
    private Label routeLabel;
    @FXML
    private Label departureLabel;
    @FXML
    private Label seatLabel;
    @FXML
    private Label totalLabel;
    @FXML
    private PaymentForm paymentForm;
    @FXML
    private Button payButton;
    @FXML
    private ComboBox<Promotion> offerBox;

    private final ViewContext context;
    private Flight flight;
    private Seat seat;
    private SearchCriteria returnTo;
    private boolean bookingInProgress;

    public PaymentViewController(ViewContext context) {
        this.context = context;
    }

    /** Supplies the details and selected seat from the flight-details screen. */
    public void showBooking(Flight flight, Seat seat, SearchCriteria searchToRestore) {
        this.flight = flight;
        this.seat = seat;
        this.returnTo = searchToRestore;
        flightLabel.setText(flight.getFlightNumber() + " · " + flight.airline().name());
        routeLabel.setText(flight.getRoute().origin().code() + " → " + flight.getRoute().destination().code());
        departureLabel.setText(Formats.dateTime(flight.getDepartureTime()));
        seatLabel.setText("Seat " + seat.label());
        long customerId = context.session().bookingFor().map(Customer::getId)
                .orElse(context.session().requireUser().getId());
        offerBox.getItems().setAll(context.backend().promotions().listApplicablePromotions(
                context.session().requireUser(), customerId, flight));
        offerBox.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Promotion offer) {
                return offer == null ? "No offer" : offer.getTitle() + " · " + offer.getDiscountPercent() + "% off";
            }
            @Override public Promotion fromString(String text) { return null; }
        });
        offerBox.valueProperty().addListener((observable, oldValue, newValue) -> updatePrice());
        offerBox.getSelectionModel().selectFirst();
        // Prefilled with the traveller's name; an agent may type a different cardholder.
        paymentForm.setCardholderName(context.session().bookingFor().map(Customer::getFullName)
                .orElse(context.session().requireUser().getFullName()));
        updatePrice();
    }

    @FXML
    private void onBack() {
        backToDetails();
    }

    @FXML
    private void onPay() {
        if (bookingInProgress) {
            return;
        }
        bookingInProgress = true;
        paymentForm.clearErrors();
        payButton.setDisable(true);
        PaymentDetails details = paymentForm.toDetails();
        boolean booked = false;
        try {
            // The traveller: the customer an agent is booking for, otherwise the logged-in customer.
            long customerId = context.session().bookingFor().map(Customer::getId)
                    .orElse(context.session().requireUser().getId());
            Promotion offer = offerBox.getValue();
            long amount = offer == null ? flight.getPriceCents() : offer.discountedPrice(flight.getPriceCents());
            BookingConfirmation booking = context.backend().booking().book(context.session().requireUser(),
                    new BookingRequest(customerId, flight.getId(), seat.id(), amount, details,
                            offer == null ? null : offer.getId()));
            booked = true;
            BookingConfirmationViewController confirmation = context.router().goTo(ViewId.BOOKING_CONFIRMATION);
            confirmation.showReservation(booking.reservation(), booking.payment().getCardLast4());
        } catch (ValidationException e) {
            paymentForm.showErrors(e.getFieldErrors());
        } catch (BookingException e) {
            Toasts.error(payButton, e.getMessage());
            if (PaymentController.DECLINED.equals(e.getMessage())) {
                paymentForm.clearCvv();
            } else if (FlightSearchController.FLIGHT_UNAVAILABLE.equals(e.getMessage())) {
                backToSearch();
            } else {
                backToDetails();
            }
        } catch (NotFoundException e) {
            Toasts.error(payButton, e.getMessage());
            backToSearch();
        } finally {
            if (!booked) {
                bookingInProgress = false;
                payButton.setDisable(false);
            }
        }
    }

    private void backToDetails() {
        FlightDetailsViewController detailsView = context.router().goTo(ViewId.FLIGHT_DETAILS);
        detailsView.showFlight(flight.getId(), returnTo);
    }

    private void backToSearch() {
        FlightSearchViewController search = context.router().goTo(ViewId.FLIGHT_SEARCH);
        if (returnTo != null) {
            search.restore(returnTo);
        }
    }

    private void updatePrice() {
        if (flight == null) return;
        Promotion offer = offerBox.getValue();
        long amount = offer == null ? flight.getPriceCents() : offer.discountedPrice(flight.getPriceCents());
        totalLabel.setText(Formats.money(amount));
        payButton.setText("Pay " + Formats.money(amount));
    }

}
