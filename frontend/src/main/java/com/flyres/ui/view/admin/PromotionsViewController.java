package com.flyres.ui.view.admin;

import static com.flyres.control.PromotionController.DESCRIPTION;
import static com.flyres.control.PromotionController.DISCOUNT;
import static com.flyres.control.PromotionController.DESTINATION;
import static com.flyres.control.PromotionController.ORIGIN;
import static com.flyres.control.PromotionController.TARGET_MONTH;
import static com.flyres.control.PromotionController.TITLE;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.domain.promotion.Promotion;
import com.flyres.domain.promotion.PromotionOverview;
import com.flyres.domain.promotion.PromotionRequest;
import com.flyres.domain.promotion.PromotionStatus;
import com.flyres.ui.component.ConfirmDialog;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.OfferCard;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import java.time.Clock;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** The administrator screen for scheduling, editing and archiving promotions. */
public class PromotionsViewController {
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMMM yyyy");

    @FXML private ComboBox<YearMonth> monthFilter;
    @FXML private Label promotionsTitle;
    @FXML private TableView<PromotionOverview> promotionTable;
    @FXML private TableColumn<PromotionOverview, String> titleColumn;
    @FXML private TableColumn<PromotionOverview, String> monthColumn;
    @FXML private TableColumn<PromotionOverview, String> statusColumn;
    @FXML private TableColumn<PromotionOverview, String> offerColumn;
    @FXML private TableColumn<PromotionOverview, String> deliveriesColumn;
    @FXML private Button newButton;
    @FXML private Button editButton;
    @FXML private Button archiveButton;
    @FXML private Label editHint;
    @FXML private VBox formCard;
    @FXML private Label formTitle;
    @FXML private TextField titleField;
    @FXML private Label titleError;
    @FXML private TextArea descriptionField;
    @FXML private Label descriptionCount;
    @FXML private Label descriptionError;
    @FXML private ComboBox<YearMonth> targetMonthBox;
    @FXML private Label targetMonthError;
    @FXML private TextField discountField;
    @FXML private Label discountError;
    @FXML private TextField originCodeField;
    @FXML private Label originCodeError;
    @FXML private TextField destinationCodeField;
    @FXML private Label destinationCodeError;
    @FXML private Label currentMonthNote;
    @FXML private Button saveButton;
    @FXML private Button cancelButton;

    private final ViewContext context;
    private FormValidator form;
    private Long editingId;

    public PromotionsViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(TITLE, titleField, titleError)
                .field(DESCRIPTION, descriptionField, descriptionError)
                .field(TARGET_MONTH, targetMonthBox, targetMonthError)
                .field(DISCOUNT, discountField, discountError)
                .field(ORIGIN, originCodeField, originCodeError)
                .field(DESTINATION, destinationCodeField, destinationCodeError);

        YearMonth current = YearMonth.now(Clock.systemDefaultZone());
        List<YearMonth> formMonths = monthRange(current);
        targetMonthBox.getItems().setAll(formMonths);
        targetMonthBox.setConverter(monthConverter());
        targetMonthBox.setValue(current);
        targetMonthBox.valueProperty().addListener((observable, oldValue, newValue) -> {
            form.clearErrors();
            currentMonthNote.setVisible(newValue != null && newValue.equals(current));
            currentMonthNote.setManaged(currentMonthNote.isVisible());
        });
        currentMonthNote.setText("Customers who already received this month's offers won't see promotions added now.");
        currentMonthNote.setVisible(true);
        currentMonthNote.setManaged(true);

        descriptionField.textProperty().addListener((observable, oldValue, text) ->
                descriptionCount.setText((text == null ? 0 : text.length()) + " / 500"));
        descriptionCount.setText("0 / 500");

        titleColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().promotion().getTitle()));
        monthColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                MONTH_LABEL.format(cell.getValue().promotion().getTargetMonth())));
        statusColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                statusLabel(cell.getValue().promotion().getStatus())));
        offerColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                OfferCard.ruleText(cell.getValue().promotion())));
        deliveriesColumn.setCellValueFactory(cell -> {
            int count = cell.getValue().deliveryCount();
            return new ReadOnlyStringWrapper("Seen by " + count + (count == 1 ? " customer" : " customers"));
        });
        Label empty = new Label("No promotions match this month.");
        empty.getStyleClass().add("empty-state");
        promotionTable.setPlaceholder(empty);
        promotionTable.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, newValue) -> updateActionStates());

        monthFilter.setConverter(monthConverter());
        List<YearMonth> months = new ArrayList<>();
        months.add(null);
        months.addAll(formMonths);
        try {
            context.backend().promotions().listPromotions(context.session().requireUser(), null).stream()
                    .map(row -> row.promotion().getTargetMonth())
                    .forEach(month -> { if (!months.contains(month)) months.add(month); });
        } catch (AccessDeniedException e) {
            Toasts.error(monthFilter, e.getMessage());
        }
        months.sort(Comparator.nullsFirst(Comparator.naturalOrder()));
        monthFilter.getItems().setAll(months);
        monthFilter.setValue(null);
        monthFilter.valueProperty().addListener((observable, oldValue, newValue) -> loadPromotions());

        formCard.setVisible(false);
        formCard.setManaged(false);
        loadPromotions();
        updateActionStates();
    }

    /** Opens the empty "New promotion" form, e.g. from the admin Home screen. */
    public void startNewPromotion() {
        onNew();
    }

    @FXML
    private void onNew() {
        editingId = null;
        formTitle.setText("New promotion");
        saveButton.setText("Create promotion");
        titleField.clear();
        descriptionField.clear();
        targetMonthBox.setValue(YearMonth.now(Clock.systemDefaultZone()));
        discountField.setText("0");
        originCodeField.clear();
        destinationCodeField.clear();
        form.clearErrors();
        showForm(true);
        titleField.requestFocus();
    }

    @FXML
    private void onEdit() {
        PromotionOverview selected = promotionTable.getSelectionModel().getSelectedItem();
        if (selected == null || !canEdit(selected)) return;
        Promotion promotion = selected.promotion();
        editingId = promotion.getId();
        formTitle.setText("Edit promotion");
        saveButton.setText("Save changes");
        titleField.setText(promotion.getTitle());
        descriptionField.setText(promotion.getDescription());
        targetMonthBox.setValue(promotion.getTargetMonth());
        discountField.setText(Integer.toString(promotion.getDiscountPercent()));
        originCodeField.setText(promotion.getOriginCode() == null ? "" : promotion.getOriginCode());
        destinationCodeField.setText(promotion.getDestinationCode() == null ? "" : promotion.getDestinationCode());
        form.clearErrors();
        showForm(true);
        titleField.requestFocus();
    }

    @FXML
    private void onSave() {
        form.clearErrors();
        int discountPercent;
        try {
            discountPercent = Integer.parseInt(discountField.getText().strip());
        } catch (RuntimeException e) {
            form.showError(DISCOUNT, "Enter a whole-number percentage from 0 to 90.");
            return;
        }
        PromotionRequest request = new PromotionRequest(titleField.getText(), descriptionField.getText(),
                targetMonthBox.getValue(), discountPercent, originCodeField.getText(), destinationCodeField.getText());
        try {
            if (editingId == null) {
                context.backend().promotions().createPromotion(context.session().requireUser(), request);
                Toasts.success(saveButton, "Promotion scheduled.");
            } else {
                context.backend().promotions().updatePromotion(context.session().requireUser(), editingId, request);
                Toasts.success(saveButton, "Promotion updated.");
            }
            showForm(false);
            loadPromotions();
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
        } catch (AccessDeniedException | BookingException | NotFoundException e) {
            Toasts.error(saveButton, e.getMessage());
        }
    }

    @FXML
    private void onCancelForm() {
        showForm(false);
    }

    @FXML
    private void onArchive() {
        PromotionOverview selected = promotionTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.promotion().getStatus() == PromotionStatus.ARCHIVED) return;
        Promotion promotion = selected.promotion();
        boolean confirmed = ConfirmDialog.show(archiveButton,
                "Archive " + promotion.getTitle() + "?",
                "Customers who haven't logged in this month won't see it. Delivery history will be kept.",
                "Archive promotion");
        if (!confirmed) return;
        try {
            context.backend().promotions().archivePromotion(context.session().requireUser(), promotion.getId());
            Toasts.success(archiveButton, "Promotion archived.");
            loadPromotions();
        } catch (AccessDeniedException | BookingException | NotFoundException e) {
            Toasts.error(archiveButton, e.getMessage());
        }
    }

    private void loadPromotions() {
        try {
            List<PromotionOverview> found = context.backend().promotions()
                    .listPromotions(context.session().requireUser(), monthFilter.getValue());
            promotionTable.getItems().setAll(found);
            promotionsTitle.setText(found.size() + (found.size() == 1 ? " promotion" : " promotions"));
            updateActionStates();
        } catch (AccessDeniedException e) {
            Toasts.error(promotionTable, e.getMessage());
        }
    }

    private void updateActionStates() {
        PromotionOverview selected = promotionTable.getSelectionModel().getSelectedItem();
        boolean canEdit = selected != null && canEdit(selected);
        editButton.setDisable(!canEdit);
        // A disabled button shows no tooltip in JavaFX, so the reason goes in a hint label beside it.
        editHint.setText(selected == null || canEdit
                ? ""
                : selected.promotion().getStatus() == PromotionStatus.ARCHIVED
                    ? "Archived promotions can't be changed."
                    : "Customers have already seen this promotion, so it can't be changed.");
        archiveButton.setDisable(selected == null || selected.promotion().getStatus() == PromotionStatus.ARCHIVED);
    }

    private static boolean canEdit(PromotionOverview overview) {
        return overview.promotion().getStatus() == PromotionStatus.SCHEDULED && overview.deliveryCount() == 0;
    }

    private void showForm(boolean visible) {
        formCard.setVisible(visible);
        formCard.setManaged(visible);
    }

    private static String statusLabel(PromotionStatus status) {
        return status == PromotionStatus.ARCHIVED ? "Archived" : "Scheduled";
    }

    private static List<YearMonth> monthRange(YearMonth first) {
        List<YearMonth> months = new ArrayList<>();
        for (int i = 0; i <= 12; i++) months.add(first.plusMonths(i));
        return months;
    }

    private static StringConverter<YearMonth> monthConverter() {
        return new StringConverter<>() {
            @Override public String toString(YearMonth month) {
                return month == null ? "All months" : MONTH_LABEL.format(month);
            }
            @Override public YearMonth fromString(String text) {
                throw new UnsupportedOperationException("The month picker is not editable");
            }
        };
    }
}
