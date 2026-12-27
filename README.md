# Any City

Name a city, and Java rebuilds it in light. Type "Athens, an hour before sunset": the program takes the buildings of Athens out of a public
dataset of 278 GB, reading about 20 MB of it, and traces every ray of sun through its streets, live, on a web page.

![Paris rises as its buildings arrive, and the sun goes down](media/page.gif)

[The video, at real speed](media/page.mp4); the picture above runs 1.5 times as fast. There is also [a flight through New York, Athens and Barcelona](https://mikepapadim.github.io/java-gpu-ai-demos/#any-city), drawn by the same kernels, but not at their live speed.

It is all Java, in one process, without a database, a map service or an API key:

- [Hardwood](https://github.com/hardwood-hq/hardwood) reads the [Overture Maps](https://overturemaps.org) buildings, Parquet files on the web, and only the row groups around that city
- [TornadoVM](https://github.com/beehive-lab/TornadoVM) compiles the rays for the GPU while the program runs: sun, shadow, light from the sky and from the houses across the street
- [jitNN](https://github.com/beestream-ai/jitNN) runs three small neural networks, trained in Java on the buildings of about 120 places, that guess the heights nobody has mapped
- [jinfer](https://github.com/qxoticai/qxotic) runs a language model on the CPU, which turns the sentence into a city, a time and a view
- [Quarkus](https://quarkus.io) puts it on a page

## Run it

```bash
jbang anycity@mikepapadim/any-city
```

Then open http://localhost:8105. It begins with Midtown, New York, which is part of the demo. You need Linux x86-64, an NVIDIA GPU with its
driver and 2 GB of free memory, and the CUDA toolkit. TornadoVM comes from Maven Central. The code has a Metal driver for Macs with it, but nobody has tested it there.

`PORT` changes the port. The server listens on localhost only. Cities are kept in `~/.cache/any-city`, 1 to 2 MB each.

The language model is a download of 2.7 GB, and only when you press the button for it. Without it, the demo finds the city in a sentence, but no times or views.

In a clone of this repository, `./run.sh` starts it with a Leyden [AOT cache](https://openjdk.org/jeps/514), which the first run records.

| One start each, RTX 3070, JDK 25.0.1 | `jbang anycity` | `./run.sh` |
|---|---:|---:|
| The page answers | 0.68 s | 0.26 s |
| The first picture is there | 3.66 s | 1.52 s |

## On the page

Drag to turn, scroll to come closer, <kbd>Shift</kbd> and drag or the arrow keys to move. The two sliders are the time by the sun and the day of the year. Click a building for its height.

**What is guessed?** shows where the heights are from. This matters: in Athens 3 % of the heights are mapped, and 3 % more have a number of floors.
The rest is a guess by the neural networks. In Midtown nearly all are mapped.

There are no streets, trees, hills or textures. The colours are made up.

[![New York by day and at night, Barcelona and Athens](media/cities.jpg)](https://mikepapadim.github.io/java-gpu-ai-demos/#any-city)

## How well it works

| City, a box of 5.2 x 5.2 km | Read | Time, RTX 3070 workstation |
|---|---:|---:|
| Athens | 22.3 MB | 5.4 s |
| New York | 11.6 MB | 6.6 s |
| Manchester | 9.3 MB | 7.9 s |
| Tokyo | 12.8 MB | 7.6 s |
| Paris | 19.0 MB | 5.3 s |

One run each, without the `building_part` file, which adds some; New York with it is 17.8 MB in 8.4 s. The networks then need 0.3 to 0.6 s for a city. The number of buildings, of heights, and the sum of the heights are the same as pyarrow finds in these five.

- **Rays:** 3,000 rays through 29,422 real shapes, compared with a search of every wall and roof: none differ. 18,849 dots of a picture by the GPU, compared with the same method run by Java: none differ.
- **Sentences:** 18 of 20 right that were written before and asked once, in seven languages, about 3 s each on an i9-14900.
- **Heights:** in eight cities that the networks had never seen, their guesses were off by 2.27 m on average, and those of a simple rule by 3.00 m: 24 % better. The limit, set before, was 15 %. That was the second try; the first one missed it, on other cities. [All numbers](docs/height-network.md)

## Licences

The code is under the Apache License 2.0. The map data is © OpenStreetMap contributors and Overture Maps Foundation, under the ODbL, including the extracts in this repository. The networks have learned from the same data. See [NOTICE](NOTICE).
