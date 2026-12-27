# The height network: tested, not used

Limit, fixed before training: mean error at least 15 % below the simple rule, in whole cities that were never learned from.
Result: **12.1 % below. Missed.** So the demo guesses with the simple rule: floors x 3.2 m where floors are known, else the median of the nearest known heights.

- Learned from 40 cities. Settings chosen on 4 others (Munich, Toronto, Philadelphia, Milan), where it was 19.9 % better.
- The 8 test cities were chosen before the first training and used once, after the settings were committed.
- "Hidden" are mapped heights that were taken away and had to be found.
- "Mean of the cities" counts each city the same, however many buildings it has.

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
