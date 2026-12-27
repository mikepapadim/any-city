# The height networks

The demo has to guess heights that nobody has mapped. The simple rule: floors x 3.2 m where floors are known, else the median of the nine nearest known heights.

Limit, fixed before the first training: mean error at least 15 % below the simple rule, in whole cities that were never learned from.

| | Better than the rule | |
|---|---:|---|
| First round | 12.1 % | missed, so the demo did not use it |
| Second round, other cities | **24.3 %** | passed, so it does |

"Hidden" are mapped heights that were taken away and had to be found; 5 % of all buildings, but at most half of the mapped ones, stayed known.
"Mean of the cities" counts each city the same, however many buildings it has.

## Second round

What changed:

- It learned from about 120 places instead of 40, 1.7 million samples. (180 were read; the others have too few mapped heights.)
- Settings were chosen on 12 cities: the 4 of the first round, and its 8 test cities, which were no longer unseen. It was 20.0 % better there.
- Three networks are asked, and the mean of their logarithms counts.
- Trust: in each city, a fifth of the heights that are known is hidden, five times. Where the rule finds them better than the networks, the demo leans towards the rule. Heights that nobody has mapped, and the hidden ones of the test, are not looked at. Without this, the result is 21.8 %.

The new test cities come from a rule, not from a result: another city of each old test city's country, by population, that has at least 400 mapped heights and was not learned from.
Greece has none left, so the next country, Turkey, stands in. They were committed before the training ([`149ec97`](https://github.com/mikepapadim/any-city/commit/149ec97)), the settings and the checksums of
the networks before the test ([`309d43d`](https://github.com/mikepapadim/any-city/commit/309d43d)), and the test was run once. It was repeated later only to check that the file in the demo gives the same numbers.

```
test Bursa,TR          420 hidden: rule  1.44 m, network  1.27 m (-12 %), with trust  1.13 m (-21 %), Trust[plain=1.0, floors=0.7]
test Marseille,FR     2110 hidden: rule  3.33 m, network  2.37 m (-29 %), with trust  2.37 m (-29 %), Trust[plain=1.0, floors=1.0]
test Kawasaki,JP       415 hidden: rule  2.55 m, network  1.83 m (-28 %), with trust  1.84 m (-28 %), Trust[plain=1.0, floors=0.6]
test Leeds,GB         2485 hidden: rule  2.10 m, network  1.60 m (-24 %), with trust  1.60 m (-24 %), Trust[plain=1.0, floors=1.0]
test Denver,US       19819 hidden: rule  2.89 m, network  1.91 m (-34 %), with trust  1.92 m (-34 %), Trust[plain=1.0, floors=0.6]
test The Hague,NL      313 hidden: rule  4.49 m, network  4.42 m (-2 %), with trust  4.10 m (-9 %), Trust[plain=1.0, floors=0.3]
test Graz,AT           207 hidden: rule  5.05 m, network  3.54 m (-30 %), with trust  3.38 m (-33 %), Trust[plain=1.0, floors=0.5]
test Brisbane,AU     12946 hidden: rule  2.15 m, network  1.84 m (-15 %), with trust  1.84 m (-15 %), Trust[plain=1.0, floors=1.0]
test mean of the cities: rule 3.00 m, network 2.35 m, -21.8 %, with trust 2.27 m, -24.3 %
```

The first number in brackets is how far a city trusts the networks where floors are not known, the second where they are: 0 is the rule, 1 the networks.

## What this does not show

- Only mapped heights can be tested. Buildings that nobody has measured may differ from those that somebody has.
- Three test cities have few hidden heights: Graz 207, The Hague 313, Kawasaki 415.
- 2.27 m is a mean. Single towers can be far off.

## First round

It learned from 40 cities. Settings were chosen on 4 others (Munich, Toronto, Philadelphia, Milan), where it was 19.9 % better. The 8 test cities were chosen before the first training and used once.

```
TEST Athens,GR         779 hidden: rule  4.13 m, network  4.13 m (+0 %) | without floors  4.14,  4.14 | with floors (11)  3.56,  3.47
TEST Paris             716 hidden: rule  6.10 m, network  3.93 m (-36 %) | without floors  8.23,  4.18 | with floors (432)  4.70,  3.77
TEST Tokyo             827 hidden: rule 12.37 m, network 10.64 m (-14 %) | without floors 23.96, 21.94 | with floors (659)  9.41,  7.77
TEST Manchester,GB    3278 hidden: rule  2.82 m, network  2.40 m (-15 %) | without floors  2.32,  1.86 | with floors (634)  4.89,  4.68
TEST Chicago          6995 hidden: rule  7.77 m, network  6.76 m (-13 %) | without floors  7.47,  5.71 | with floors (3559)  8.06,  7.78
TEST Amsterdam       41999 hidden: rule  3.00 m, network  3.46 m (+15 %) | without floors  2.89,  3.37 | with floors (6584)  3.58,  3.96
TEST Vienna           1989 hidden: rule  7.75 m, network  6.96 m (-10 %) | without floors  7.39,  5.51 | with floors (1221)  7.97,  7.87
TEST Sydney            882 hidden: rule  4.23 m, network  4.04 m (-4 %) | without floors  2.05,  2.04 | with floors (295)  8.57,  8.04
TEST mean of the cities: rule 6.02 m, network 5.29 m, -12.1 %
```

## Train it again

`src/test/java/demo/app/Fetch.java` reads cities into the cache, and `Training.java` learns from all that are there, except for the tuning and test cities.
