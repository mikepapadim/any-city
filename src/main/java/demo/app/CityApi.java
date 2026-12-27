package demo.app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/** Facts for the page, for run.sh and for check-demo.sh; and the way to another city. */
@Path("/api")
public class CityApi {

    /** {@code gpuMillis} is 0 until the GPU has answered. */
    public record Server(String version, int java, long startMillis, long gpuMillis, boolean aotCache) {
    }

    public record Goal(String name, double lon, double lat) {
    }

    private static final Map<String, String> CODE = Map.of("read", "Overture", "wish", "Wish", "march", "Rays", "light", "Rays", "steady", "Light", "plan", "Eye", "network", "Guesser");
    private static volatile long startMillis;

    /** What the page types, and what was understood. {@code others} have the same name. {@code hour} is null and the numbers are 0 where the sentence says nothing. */
    public record Sentence(String text) {
    }

    public record Understood(Places.Place place, List<Places.Place> others, Double hour, int day, float distance, float pitch, boolean byModel, double seconds, String problem) {
    }

    @Inject
    Studio studio;

    @Inject
    Language language;

    @ConfigProperty(name = "quarkus.http.port")
    int port;

    void started(@Observes StartupEvent event) {
        startMillis = Start.millis();
        Logger.getLogger("Quarkus").infof("Quarkus started in %d ms, open http://localhost:%d", startMillis, port);
    }

    @GET
    @Path("/server")
    public Server server() {
        return new Server(Quarkus.class.getPackage().getImplementationVersion(), Runtime.version().feature(), startMillis, studio.gpuMillis(), Start.AOT_CACHE);
    }

    @GET
    @Path("/status")
    public Studio.Status status() {
        return studio.status();
    }

    @GET
    @Path("/places")
    public List<Places.Place> places(@QueryParam("like") String like) {
        language.wake();
        return like == null ? List.of() : Places.like(like, 7);
    }

    @POST
    @Path("/go")
    public void go(Goal goal) {
        if (goal == null || goal.name == null || goal.name.length() > 100 || !(Math.abs(goal.lon) <= 180) || !(Math.abs(goal.lat) <= 80)) {
            throw new BadRequestException();
        }
        studio.go(goal.name, goal.lon, goal.lat);
    }

    @POST
    @Path("/wish")
    public Understood wish(Sentence sentence) throws InterruptedException {
        if (sentence == null || sentence.text == null || sentence.text.isBlank() || sentence.text.length() > 200) {
            throw new BadRequestException();
        }
        var heard = language.hear(sentence.text.strip());
        var answer = heard.answer();
        var others = answer.place() == null ? List.<Places.Place>of() : Places.all(answer.place().name()).stream().filter(p -> !p.equals(answer.place()) && p.people() >= 100_000).limit(3).toList();
        return new Understood(answer.place(), others, Double.isNaN(answer.hour()) ? null : answer.hour(), answer.day(), answer.distance(), answer.pitch(), heard.byModel(), heard.seconds(), heard.problem());
    }

    @GET
    @Path("/language")
    public Language.State language() {
        return language.state();
    }

    @POST
    @Path("/language")
    public void fetchLanguage() {
        language.fetch();
    }

    /** The sources as they are, for "Show the code". */
    @GET
    @Path("/code/{part}")
    public String code(@PathParam("part") String part) {
        String file = CODE.get(part);
        if (file == null) {
            throw new NotFoundException();
        }
        try (var in = CityApi.class.getResourceAsStream("/code/" + file + ".java")) {
            String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return all.substring(all.indexOf('\n', all.indexOf("// tag::" + part + "[]")) + 1, all.indexOf("// end::" + part + "[]")).stripTrailing().stripIndent();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
