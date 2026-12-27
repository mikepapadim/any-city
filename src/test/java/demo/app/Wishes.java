package demo.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

/** Asks the model 40 sentences whose answers were written down before: {@code Wishes <model file> [every how many] [other list]}. */
final class Wishes {

    public static void main(String[] args) throws Exception {
        var model = Wish.model(Path.of(args[0]));
        int right = 0;
        int all = 0;
        int every = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        int number = 0;
        double longest = 0;
        double sum = 0;
        for (String line : Files.readAllLines(Path.of("src/test/resources", args.length > 2 ? args[2] : "wishes.tsv"))) {
            if (line.startsWith("#") || number++ % every != 0) {
                continue;
            }
            String[] part = line.split("\\|");
            long start = System.nanoTime();
            String wrong;
            try {
                wrong = wrong(Wish.ask(model, part[0]), part);
            } catch (RuntimeException e) {
                wrong = e.toString();
            }
            double seconds = (System.nanoTime() - start) / 1e9;
            all++;
            sum += seconds;
            longest = Math.max(longest, seconds);
            if (wrong.isEmpty()) {
                right++;
            }
            System.out.printf("%4.1f s %s %s: %s%n", seconds, wrong.isEmpty() ? "right" : "WRONG", part[0], wrong);
        }
        System.out.printf("%d of %d right, %.1f s each, longest %.1f s%n", right, all, sum / all, longest);
        System.exit(0);
    }

    private static String wrong(Wish.Answer said, String[] part) {
        var wrong = new StringBuilder();
        String city = said.place() == null ? "-" : said.place().name() + "," + said.place().country();
        String[] name = part[1].split(",");
        boolean same = said.place() == null ? part[1].equals("-") : name.length == 2 && said.place().country().equals(name[1])
                && (Places.plain(said.place().name()).equals(Places.plain(name[0])) || Places.plain(said.place().own()).equals(Places.plain(name[0])));
        if (!same) {
            wrong.append("city ").append(city).append("; ");
        }
        if (part[2].equals("-") != Double.isNaN(said.hour())) {
            wrong.append("hour ").append(said.hour()).append("; ");
        } else if (!part[2].equals("-")) {
            double from = Double.parseDouble(part[2]);
            double to = Double.parseDouble(part[3]);
            boolean in = from <= to ? said.hour() >= from && said.hour() <= to : said.hour() >= from || said.hour() <= to;
            if (!in) {
                wrong.append("hour ").append(said.hour()).append("; ");
            }
        }
        int month = said.day() == 0 ? 0 : LocalDate.ofYearDay(2027, said.day()).getMonthValue();
        if (month != (part[4].equals("-") ? 0 : Integer.parseInt(part[4]))) {
            wrong.append("month ").append(month).append("; ");
        }
        String view = said.distance() == 0 ? "-" : said.distance() > 1000 ? "high" : "low";
        if (!view.equals(part[5])) {
            wrong.append("view ").append(view).append("; ");
        }
        return wrong.toString();
    }
}
