package demo.app;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.qxotic.jinfer.langchain4j.JinferChatModel;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * What a sentence asks for. A language model in jinfer, on the CPU, only fills in a form; this code looks up the city, works out the time from
 * the sun, and drops whatever makes no sense. Belongs to one thread.
 */
final class Wish {

    /**
     * @param place null if the sentence names none that is known
     * @param hour by the sun, or NaN if the sentence does not say
     * @param day of the year, or 0
     * @param distance in metres, or 0
     * @param pitch in degrees, or 0
     */
    record Answer(Places.Place place, double hour, int day, float distance, float pitch) {
    }

    // tag::wish[]
    private static final SystemMessage FORM = SystemMessage.from("""
            Someone says which city they want to see, and when. Answer with JSON on one line and nothing else. Leave out every field the sentence says nothing about.
            city: its usual English name, without the country. If a landmark is named, the city where it stands.
            country: two letters such as GR, if the sentence names a country, a state or a region.
            event: one of dawn, sunrise, morning, noon, afternoon, sunset, dusk, night, midnight. Evening is sunset. Golden hour is 45 minutes before sunset.
            minutes: how many minutes from the event, if the sentence says so; an hour is 60.
            side: before or after the event, only together with minutes.
            clock: a time such as 17:30, only if the sentence has one.
            month: 1 to 12, only if a month or a date is named.
            season: spring, summer, autumn or winter, only if named.
            view: high for from above, a plane or a bird; low for near the ground or the roofs; only if the sentence says from where to look.
            Example: "Oslo from above in May, ten minutes after sunset" is {"city":"Oslo","event":"sunset","minutes":10,"side":"after","month":5,"view":"high"}
            The sentence can be in any language.""");

    static Answer ask(ChatModel model, String sentence) {
        String said = model.chat(UserMessage.from(sentence)).aiMessage().text(); // the model has read the form already
        return check(said, sentence);
    }
    // end::wish[]

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> NORTH = Set.of("spring", "summer", "autumn", "winter");
    private static final Map<String, Integer> SEASON = Map.of("spring", 110, "summer", 172, "autumn", 290, "winter", 355);

    /** The model, which reads the form once and keeps what it made of it. */
    static ChatModel model(Path file) {
        // more threads than fast cores make it slower, and leave nothing for others
        System.getProperties().putIfAbsent("jinfer.threads", "" + Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8));
        var model = JinferChatModel.builder().modelPath(file).contextCapacity(2048).temperature(0.0).maxOutputTokens(120).thinking(false).build();
        return model.withCachedPrompt(List.of(FORM), List.of());
    }

    /** Takes from the form what makes sense. */
    static Answer check(String said, String sentence) {
        JsonNode form = JSON.createObjectNode();
        int from = said.indexOf('{');
        int to = said.lastIndexOf('}');
        if (from >= 0 && to > from) {
            try {
                form = JSON.readTree(said.substring(from, to + 1));
            } catch (RuntimeException e) {
                // no form, so only the name of the city is looked for
            }
        }
        var place = place(text(form, "city"), text(form, "country"), sentence);
        double lat = place == null ? 45 : place.lat();
        int month = number(form, "month");
        int day = 0;
        if (month >= 1 && month <= 12) {
            day = LocalDate.of(2027, month, 15).getDayOfYear();
        } else if (NORTH.contains(text(form, "season"))) {
            day = SEASON.get(text(form, "season"));
            if (lat < 0) {
                day = (day + 181) % 365 + 1; // it is the other way round there
            }
        }
        double hour = hour(text(form, "clock"), text(form, "event"), text(form, "side").equals("before") ? -Math.abs(number(form, "minutes")) : number(form, "minutes"), lat, day == 0 ? 172 : day);
        String view = text(form, "view");
        return new Answer(place, hour, day, view.equals("high") ? 3600 : view.equals("low") ? 420 : 0, view.equals("high") ? 50 : view.equals("low") ? 11 : 0);
    }

    private static Places.Place place(String city, String country, String sentence) {
        if (!city.isEmpty()) {
            var same = Places.all(city);
            var there = same.stream().filter(p -> p.country().equalsIgnoreCase(country)).findFirst();
            if (there.isPresent()) {
                return there.get();
            }
            if (!same.isEmpty()) {
                return same.getFirst();
            }
        }
        return Places.in(sentence);
    }

    private static double hour(String clock, String event, int minutes, double lat, int day) {
        if (clock.matches("\\d{1,2} ?[:.h] ?\\d{2}")) {
            String[] part = clock.split(" ?[:.h] ?");
            double hour = Integer.parseInt(part[0]) + Integer.parseInt(part[1]) / 60.0;
            if (hour < 24 && Integer.parseInt(part[1]) < 60) {
                return hour;
            }
        }
        double rise = rise(lat, day);
        double set = 24 - rise;
        double hour = switch (event) {
            case "dawn" -> rise - 0.4;
            case "sunrise" -> rise + 0.1;
            case "morning" -> (rise + 12) / 2;
            case "noon" -> 12;
            case "afternoon" -> (12 + set) / 2;
            case "sunset" -> set - 0.1;
            case "dusk" -> set + 0.4;
            case "night" -> Math.min(set + 2, 23.9);
            case "midnight" -> 0;
            default -> Double.NaN;
        };
        return (hour + Math.clamp(minutes, -360, 360) / 60.0 + 24) % 24; // NaN stays NaN
    }

    /** When the sun comes up; 0 where it does not set and 12 where it does not rise. */
    static double rise(double lat, int day) {
        for (double hour = 0; hour < 12; hour += 1 / 60.0) {
            if (Sun.at(lat, day, hour).height() > 0) {
                return hour;
            }
        }
        return 12;
    }

    private static String text(JsonNode form, String name) {
        var node = form.get(name);
        return node == null || !node.isString() ? "" : name.equals("city") ? node.asString().strip() : node.asString().strip().toLowerCase(Locale.ROOT);
    }

    private static int number(JsonNode form, String name) {
        var node = form.get(name);
        return node == null || !node.isIntegralNumber() || !node.canConvertToInt() ? 0 : node.asInt();
    }

    private Wish() {
    }
}
