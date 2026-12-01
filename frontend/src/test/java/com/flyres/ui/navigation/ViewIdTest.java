package com.flyres.ui.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.domain.user.Role;
import java.util.List;
import org.junit.jupiter.api.Test;

class ViewIdTest {

    @Test
    void sidebarItems_devModeOff_hidesComponentsForEveryRole() {
        for (Role role : Role.values()) {
            assertFalse(ViewId.sidebarItems(role, false).contains(ViewId.COMPONENT_DEMO), role.name());
        }
    }

    @Test
    void sidebarItems_devModeOn_showsComponentsForEveryRole() {
        for (Role role : Role.values()) {
            List<ViewId> items = ViewId.sidebarItems(role, true);
            assertTrue(items.contains(ViewId.COMPONENT_DEMO), role.name());
            assertEquals(ViewId.COMPONENT_DEMO, items.get(items.size() - 1), role.name());
        }
    }

    @Test
    void sidebarItems_devModeOff_keepsEveryOtherScreen() {
        for (Role role : Role.values()) {
            List<ViewId> withDev = ViewId.sidebarItems(role, true);
            List<ViewId> withoutDev = ViewId.sidebarItems(role, false);

            assertEquals(withDev.stream().filter(view -> view != ViewId.COMPONENT_DEMO).toList(), withoutDev,
                    role.name());
        }
    }

    @Test
    void sidebarItems_admin_releaseSidebar() {
        assertEquals(List.of(ViewId.HOME, ViewId.SCHEDULE, ViewId.MANAGE_FLIGHTS, ViewId.ROUTES, ViewId.AIRCRAFT,
                ViewId.PROMOTIONS, ViewId.ACCOUNT), ViewId.sidebarItems(Role.ADMIN, false));
    }

    @Test
    void sidebarItems_offers_areCustomerOnly() {
        assertTrue(ViewId.sidebarItems(Role.CUSTOMER, false).contains(ViewId.OFFERS));
        assertFalse(ViewId.sidebarItems(Role.AGENT, false).contains(ViewId.OFFERS));
        assertFalse(ViewId.sidebarItems(Role.ADMIN, false).contains(ViewId.OFFERS));
    }

    @Test
    void isDevMode_followsTheSystemProperty() {
        String before = System.getProperty(ViewId.DEV_MODE_PROPERTY);
        try {
            System.setProperty(ViewId.DEV_MODE_PROPERTY, "true");
            assertTrue(ViewId.isDevMode());
            assertTrue(ViewId.sidebarItems(Role.CUSTOMER).contains(ViewId.COMPONENT_DEMO));

            System.clearProperty(ViewId.DEV_MODE_PROPERTY);
            assertFalse(ViewId.isDevMode());
            assertFalse(ViewId.sidebarItems(Role.CUSTOMER).contains(ViewId.COMPONENT_DEMO));
        } finally {
            if (before == null) {
                System.clearProperty(ViewId.DEV_MODE_PROPERTY);
            } else {
                System.setProperty(ViewId.DEV_MODE_PROPERTY, before);
            }
        }
    }
}
