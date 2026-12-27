package demo.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** What the model writes is not trusted. */
class WishTest {

    @Test
    void formIsTurnedIntoTheSun() {
        var answer = Wish.check("{\"city\":\"Athens\",\"country\":\"GR\",\"event\":\"sunset\",\"minutes\":60,\"side\":\"before\",\"clock\":\"\",\"month\":0,\"season\":\"\",\"view\":\"high\"}", "");
        assertEquals("GR", answer.place().country());
        assertEquals(24 - Wish.rise(answer.place().lat(), 172) - 1.1, answer.hour(), 0.01);
        assertEquals(0, answer.day());
        assertTrue(answer.distance() > 1000);
    }

    @Test
    void seasonsAreTheOtherWayRoundInTheSouth() {
        assertEquals(172, Wish.check("{\"city\":\"Paris\",\"season\":\"summer\"}", "").day());
        int day = Wish.check("{\"city\":\"Sydney\",\"season\":\"summer\"}", "").day();
        assertTrue(day > 340 || day < 20, "day " + day);
    }

    @Test
    void clocksAreWrittenInManyWays() {
        for (String clock : new String[] {"8:30", "08:30", "8h30", "8 h 30", "8.30"}) {
            assertEquals(8.5, Wish.check("{\"city\":\"Paris\",\"clock\":\"" + clock + "\"}", "").hour(), 0.001, clock);
        }
        assertTrue(Double.isNaN(Wish.check("{\"clock\":\"12:75\"}", "").hour()));
    }

    @Test
    void placesWithoutPopulationCountsAreThere() {
        assertEquals("PT", Places.named("Porto").country());
        assertEquals("ES", Places.all("Valencia").get(1).country());
    }

    @Test
    void nonsenseIsDropped() {
        for (String said : new String[] {"", "I cannot do that", "{", "{\"city\":7,\"month\":\"May\",\"minutes\":1e99}", "{\"city\":\"Qqqqx\",\"month\":13,\"clock\":\"99:99\",\"event\":\"party\",\"view\":\"inside\"}", "[1]", "}{"}) {
            var answer = Wish.check(said, "please show me Rome");
            assertEquals("Rome", answer.place().name(), said);
            assertTrue(Double.isNaN(answer.hour()), said);
            assertEquals(0, answer.day(), said);
            assertEquals(0, answer.distance(), said);
            assertNull(Wish.check(said, "qqqqx").place(), said);
        }
    }

    @Test
    void sunThatNeverSetsOrRises() {
        for (int month : new int[] {6, 12}) {
            for (String event : new String[] {"dawn", "sunrise", "morning", "noon", "sunset", "dusk", "night", "midnight"}) {
                var answer = Wish.check("{\"city\":\"Tromso\",\"event\":\"" + event + "\",\"minutes\":-999999,\"month\":" + month + "}", "Oslo");
                assertNotNull(answer.place());
                assertTrue(answer.hour() >= 0 && answer.hour() < 24, event + " " + answer.hour());
            }
        }
    }
}
