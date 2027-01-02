# How VocabSprig teaches, and why

## What the app measures

Each meaning of a word is tracked on its own, with two separate memories: **recognising** it and
**producing** it. Listening, spelling, collocation, register and pronunciation are recorded as their own
skills, so an easy multiple-choice answer never counts as being able to use a word.

A word counts as **newly retained** only when all of this is true:

- it was not already known: a word you typed before it was taught, or said you knew and then recalled, is
  recorded as known before and never counts as newly learned;
- you recalled it correctly, without help, on three different study days;
- at least one of those was you producing the word yourself;
- you also got a fresh question right at least 168 hours after first learning it;
- you have not since failed it without recovering.

Retries, answers after a hint, free writing and other unmarked practice never count toward this. A later
miss removes the current credit until you recall the word again on a later day; the first achievement stays
in your history.

## Scheduling

Reviews use **FSRS-6**, ported from [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs) 6.3.5 with
its default parameters, no random fuzz (so two of your devices agree on dates) and a default desired
retention of 0.90 that you can change. The port is checked against reference results from py-fsrs and
[fsrs-rs](https://github.com/open-spaced-repetition/fsrs-rs).

## Meeting a new word

A word you have not met is **taught first**. Nobody can type a word they have never seen, so the app no
longer asks for one before showing it. Words arrive in groups of at most three:

1. A card for each word: meaning, part of speech, an example, common combinations and audio. "I know this
   word: check me later" leaves the word out and checks it on another day.
2. Then you pick each one out: which of four words fits a meaning, what a word means in a sentence, or which
   word you heard. The four words share a part of speech and level, and only one fits.
3. With every word met, you fill gaps with the words offered, build a sentence and choose a common
   combination.
4. Where the packaged material has one, a short passage and a listening question use the words together.
5. After that other work, you type each word into a sentence with no choices.
6. The lesson ends with a sentence or short task of your own, which is practice and is not marked.

A lesson normally introduces **five** words: three after more than three days away, four when recall over the
last two weeks has been below 60%, up to seven above 90%, and never more than the time allows.

## Checking rather than assuming

Picking a word out of four is recognition, not knowledge. The optional starting-point check asks only that
kind of question. A word you pick correctly is neither mastered nor left out: on a later day you are asked to
type it, with its meaning and first letter shown. If you cannot, it is taught at once. A word you say you know
is checked the same way. Recall with the first letter shown is counted apart from recall without help.

## Planning a lesson

Due reviews come first, then the checks above (at most three), then new words. A word found missing is taught
later if the lesson stops first. A topic is treated as weak only after enough unaided recalls show it, and
every fifth theme choice checks a topic that has not been looked at lately. Today, the lesson plan and the
Learn screen describe the same next lesson. Days you mark as away in your plan are left out of the days that
remain, send no reminders and never break a streak. How this compares with plainer strategies for simulated learners
is in [planner-evaluation.md](planner-evaluation.md).

## After a miss

A miss shows the answer and another example of the word. A missed recall then comes back at the end of the
same session on a different card, at most twice, until you get it once without help. These re-asks are
practice: they do not change a review date. A second miss of the same question also shows common pairings
and the usage note. After three misses in the last five attempts the feedback always does, and the word is
re-asked only once, by ear where the device can speak.

## Your own sentences

A lesson ends with a short, unmarked writing task, as the lesson structure asks. Beyond that, the app offers
sentence practice only for words you have already recalled, because writing sentences while first learning
a word can get in the way of learning its form. With the optional sentence checker installed, a first
sentence with a clear verdict counts toward the word's usage skill only, never toward recall or review dates.
A correction elsewhere in the sentence says nothing about the word, and hiding a verdict withdraws it.

## The weekly check

Reviews favour words you find hard, so they cannot show how much you still remember in general. Once a week
the app offers a few words picked at random from those you knew before or have retained, taking turns
between the two groups, between recognising and producing, and between topics and levels. Each uses a
sentence you have not seen. The results are reported apart from reviews, never change a review date, and
show as counts until there are at least 20. A retained word you miss is treated as forgotten and comes back;
a word you knew before and now miss is taught like a new one.

## The starting-point check

The optional check asks "which word means this?" about single words you have not met, and steps through
frequency bands: two correct answers in a row move up a band and a miss moves down. It asks 12 to 24
questions, and you can stop at any time. Skips and answers you mark as guesses count neither way, and with
fewer than six answers that do count, the level of new words stays as it was. It chooses which new words come
first, and words you miss are taught before others when your goal includes them. It is not a calibrated test,
a test score or a level of English.

## The research behind the design

| Design choice | Source | How far it goes |
|---|---|---|
| Spread practice over days | Kim, S. K., & Webb, S. (2022). The effects of spaced practice on second language learning: A meta-analysis. *Language Learning, 72*(1), 269–319. [doi:10.1111/lang.12479](https://doi.org/10.1111/lang.12479) | 48 experiments: spacing helped, and longer gaps did better than shorter ones on delayed tests. It does not prove this app's exact schedule. |
| Recall successfully on several separate days | Rawson, K. A., & Dunlosky, J. (2022). Successive relearning: An underexplored but potent technique for obtaining and maintaining knowledge. *Current Directions in Psychological Science, 31*(4), 362–368. [doi:10.1177/09637214221100484](https://doi.org/10.1177/09637214221100484) | A review of evidence for relearning across sessions. The three-day rule is our choice. |
| Recall rather than reread | Rowland, C. A. (2014). The effect of testing versus restudy on retention: A meta-analytic review of the testing effect. *Psychological Bulletin, 140*(6), 1432–1463. [doi:10.1037/a0037559](https://doi.org/10.1037/a0037559) | Mostly not second-language vocabulary. |
| Re-ask a miss until it is recalled | Rawson, K. A., & Dunlosky, J. (2011). Optimizing schedules of retrieval practice for durable and efficient learning: How much is enough? *Journal of Experimental Psychology: General, 140*(3), 283–302. [doi:10.1037/a0023956](https://doi.org/10.1037/a0023956) | Studied with course concepts, not L2 words; the limit of two is our choice. |
| Recognising is easier than producing | Laufer, B., & Goldstein, Z. (2004). Testing vocabulary knowledge: Size, strength, and computer adaptiveness. *Language Learning, 54*(3), 399–436. [doi:10.1111/j.0023-8333.2004.00260.x](https://doi.org/10.1111/j.0023-8333.2004.00260.x) | Supports tracking the two separately. |
| Show more than right or wrong | Van der Kleij, F. M., Feskens, R. C. W., & Eggen, T. J. H. M. (2015). Effects of feedback in a computer-based learning environment on students' learning outcomes: A meta-analysis. *Review of Educational Research, 85*(4), 475–511. [doi:10.3102/0034654314564881](https://doi.org/10.3102/0034654314564881) | Across subjects; gains in languages were smaller than in mathematics. |
| Sentence writing comes later | Barcroft, J. (2004). Effects of sentence writing in second language lexical acquisition. *Second Language Research, 20*(4), 303–334. [doi:10.1191/0267658304sr233oa](https://doi.org/10.1191/0267658304sr233oa) | About first exposure; it does not test this app's later practice. |
| Words differ in how widely they are known | Brysbaert, M., Keuleers, E., & Mandera, P. (2021). Which words do English non-native speakers know? *Second Language Research, 37*(2), 207–231. [doi:10.1177/0267658320934526](https://doi.org/10.1177/0267658320934526) | Background only. The app orders words by the goal and by subtitle frequency ([difficulty.md](difficulty.md)); none of these norms are included. |
| What a calibrated vocabulary test would need | Tseng, W.-T. (2016). Measuring English vocabulary size via computerized adaptive testing. *Computers & Education, 97*, 69–85. [doi:10.1016/j.compedu.2016.02.018](https://doi.org/10.1016/j.compedu.2016.02.018) | Explains why the starting check is only an estimate: our items are not calibrated. |
| Gentle, self-directed motivation | Sailer, M., & Homner, L. (2020). The gamification of learning: A meta-analysis. *Educational Psychology Review, 32*, 77–112. [doi:10.1007/s10648-019-09498-w](https://doi.org/10.1007/s10648-019-09498-w); Li, L., Hew, K. F., & Du, J. (2024). Gamification enhances student intrinsic motivation, perceptions of autonomy and relatedness, but minimal impact on competency. *Educational Technology Research and Development, 72*, 765–796. [doi:10.1007/s11423-023-10337-7](https://doi.org/10.1007/s11423-023-10337-7) | About motivation, not language gains. |
| Show streaks carefully | Silverman, J., & Barasch, A. (2023). On or off track: How (broken) streaks affect consumer decisions. *Journal of Consumer Research, 49*(6), 1095–1117. [doi:10.1093/jcr/ucac029](https://doi.org/10.1093/jcr/ucac029) | About engagement with logged behaviour, not learning. |

## What is not established

The one-week check, the three study days, the size of a lesson and the other thresholds are design choices,
not published guarantees. Nothing in the app predicts an exam result, and no study has tested VocabSprig
itself.
