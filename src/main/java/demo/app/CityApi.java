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

    private static final Map<String, String> CODE = Map.of("read", "Overture", "march", "Rays", "light", "Rays", "steady", "Light", "plan", "Eye");
    private static volatile long startMillis;

    @Inject
    Studio studio;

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
