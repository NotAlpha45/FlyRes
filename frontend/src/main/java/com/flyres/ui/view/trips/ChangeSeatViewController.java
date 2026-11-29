package com.flyres.ui.view.trips;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.booking.ReservationDetails;
import com.flyres.domain.flight.FlightDetails;
import com.flyres.domain.flight.Seat;
import com.flyres.ui.component.ConfirmDialog;
import com.flyres.ui.component.Formats;
import com.flyres.ui.component.SeatMapView;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;

/**
 * &lt;&lt;boundary&gt;&gt; Change the seat of an upcoming trip: shows the flight's seat map with the current
 * seat outlined, and moves the trip with one {@code BookingController.changeSeat} call. The fare, payment
 * and confirmation code stay the same.
 */
public class ChangeSeatViewController {

    @FXML
    private Label flightLabel;
    @FXML
    private Label currentSeatLabel;
    @FXML
    private SeatMapView seatMap;
    @FXML
    private Label selectionLabel;
    @FXML
    private Button changeButton;

    private final ViewContext context;
    private Reservation reservation;
    /** Where Back and a successful change go: the trip's details, or an agent's customer profile. */
    private Runnable back = () -> { };
    /** False when an agent changes a customer's seat, so the wording says "the" instead of "your". */
    private boolean ownTrip = true;

    public ChangeSeatViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        seatMap.selectedSeatProperty().addListener((observable, previous, seat) -> showSelection(seat));
    }

    /** Shows the seat map for {@code trip}; Back and a successful change return to the trip's details. */
    public void showTrip(ReservationDetails trip) {
        long reservationId = trip.summary().reservation().getId();
        showTrip(trip, () -> {
            TripDetailsViewController details = context.router().goTo(ViewId.TRIP_DETAILS);
            details.showTrip(reservationId);
        });
    }

    /**
     * Shows the seat map for {@code trip}; Back and a successful change run {@code back}, e.g. an agent's
     * return to the customer's profile (FLY-15).
     */
    public void showTrip(ReservationDetails trip, Runnable back) {
        this.back = back;
        this.reservation = trip.summary().reservation();
        this.ownTrip = reservation.getCustomerId() == context.session().requireUser().getId();
        flightLabel.setText(reservation.getFlight().getFlightNumber() + " · "
                + reservation.getFlight().getRoute().origin().code() + " → "
                + reservation.getFlight().getRoute().destination().code() + " · "
                + Formats.dateTime(reservation.getFlight().getDepartureTime()));
        currentSeatLabel.setText((ownTrip ? "Your seat is " : "The current seat is ") + reservation.getSeat().label()
                + ". Pick a free seat to move to; " + (ownTrip ? "your" : "the") + " fare stays "
                + Formats.money(reservation.getAmountCents()) + ".");
        seatMap.setHighlightedSeat(reservation.getSeat());
        loadSeats();
    }

    @FXML
    private void onBack() {
        back.run();
    }

    @FXML
    private void onRefresh() {
        loadSeats();
    }

    /** Confirms the move, then changes the seat with one control call and returns to the trip. */
    @FXML
    private void onChangeSeat() {
        Seat target = seatMap.getSelectedSeat();
        if (target == null) {
            return;
        }
        String whose = ownTrip ? "your" : "the";
        boolean confirmed = ConfirmDialog.show(changeButton, ownTrip ? "Change your seat?" : "Change the seat?",
                "Move from " + reservation.getSeat().label() + " to " + target.label() + " on "
                        + reservation.getFlight().getFlightNumber() + "? " + (ownTrip ? "Your" : "The")
                        + " fare stays " + Formats.money(reservation.getAmountCents()) + " and " + whose
                        + " confirmation code stays " + reservation.getConfirmationCode() + ".",
                "Change seat");
        if (!confirmed) {
            return;
        }
        try {
            context.backend().booking().changeSeat(context.session().requireUser(), reservation.getId(), target.id());
        } catch (BookingException e) {
            // Seat just taken, or the trip was cancelled/departed meanwhile: say why and refresh the map.
            Toasts.error(changeButton, e.getMessage());
            loadSeats();
            return;
        } catch (NotFoundException | AccessDeniedException e) {
            Toasts.error(changeButton, e.getMessage());
            onBack();
            return;
        }
        Toasts.success(changeButton, "Seat changed to " + target.label() + ".");
        onBack();
    }

    private void loadSeats() {
        FlightDetails details;
        try {
            details = context.backend().flightSearch()
                    .getFlightDetails(context.session().requireUser(), reservation.getFlight().getId());
        } catch (NotFoundException e) {
            // The flight departed or was removed while the screen was open.
            Toasts.error(changeButton, e.getMessage());
            onBack();
            return;
        }
        seatMap.setSeats(details.seatRows(), details.seatsPerRow(), details.seats());
        showSelection(seatMap.getSelectedSeat());
    }

    private void showSelection(Seat seat) {
        changeButton.setDisable(seat == null);
        selectionLabel.setText(seat == null
                ? "Pick a free seat on the map."
                : "Move from " + reservation.getSeat().label() + " to " + seat.label());
    }
}
