# Tutor evaluation

Desktop measurement of the app's tutor code and prompts. It is not a phone measurement.
References were written for this project and have not been reviewed by a second person.
Open answers are checked only for the listed properties; their quality is unreviewed.

- **Split:** full
- **Model:** gemma-4-e2b-it (sha256 3bbd6af6e175…, revision c6a1202a)
- **Runtime:** LiteRT-LM 0.21.0 (desktop, litertlm-jvm)
- **Prompts:** tutor.prompts.3
- **Processor:** GPU
- **Optimiser:** GPU median 87 ms, cold load 2219 ms, 3/3 probes; CPU median 424 ms, cold load 1589 ms, 3/3 probes
- **Machine:** Intel(R) Core(TM) i7-14700F, 28 threads, 61 GB RAM, NVIDIA GeForce RTX 5080, Linux 7.0.0-48-generic
- **Cancellation midway:** passed
- **Commit:** e6dbb9659c
- **Run:** 2026-12-31T14:37:38Z to 2026-12-31T15:03:33Z

## Results by task

| Task | Cases | Passed | Failed | Other correction | Abstained | Invalid | Error | Pass rate |
|---|---|---|---|---|---|---|---|---|
| questions | 200/200 | 165 | 35 | 0 | 0 | 0 | 0 | 82.5% (165 of 200; 95% CI 76.6%–87.1%) |
| valid | 200/200 | 189 | 2 | 0 | 0 | 9 | 0 | 94.5% (189 of 200; 95% CI 90.4%–96.9%) |
| errors | 300/300 | 224 | 52 | 23 | 0 | 1 | 0 | 74.7% (224 of 300; 95% CI 69.5%–79.3%) |
| usage | 200/200 | 164 | 17 | 0 | 0 | 19 | 0 | 82.0% (164 of 200; 95% CI 76.1%–86.7%) |
| contrasts | 150/150 | 102 | 48 | 0 | 0 | 0 | 0 | 68.0% (102 of 150; 95% CI 60.2%–74.9%) |
| collocations | 150/150 | 140 | 10 | 0 | 0 | 0 | 0 | 93.3% (140 of 150; 95% CI 88.2%–96.3%) |
| practice | 150/150 | 138 | 12 | 0 | 0 | 0 | 0 | 92.0% (138 of 150; 95% CI 86.5%–95.4%) |
| regional | 100/100 | 85 | 13 | 0 | 0 | 2 | 0 | 85.0% (85 of 100; 95% CI 76.7%–90.7%) |
| paragraphs | 100/100 | 76 | 14 | 8 | 0 | 2 | 0 | 76.0% (76 of 100; 95% CI 66.8%–83.3%) |
| ambiguous | 150/150 | 114 | 29 | 2 | 0 | 5 | 0 | 76.0% (114 of 150; 95% CI 68.6%–82.1%) |

## Release gates

| Gate | Aim | Measured |
|---|---|---|
| Structured record valid on the first attempt | ≥ 99% | 95.7% (978 of 1022; 95% CI 94.3%–96.8%) |
| Structured record valid after one retry | — | 96.3% (984 of 1022; 95% CI 94.9%–97.3%) |
| Target-word usage judged correctly | ≥ 90% | 82.0% (164 of 200; 95% CI 76.1%–86.7%) |
| Mandatory corrections of acceptable text | ≤ 5% | 5.4% (25 of 467; 95% CI 3.7%–7.8%) |
| Meaning preserved in corrections | ≥ 95% | Not established: 317 match a reference; 33 need human review |

- Errors missed (no correction on a faulty text): 17.6% (75 of 425; 95% CI 14.3%–21.6%)
- Corrections that match a reference exactly: 90.6% (317 of 350; 95% CI 87.1%–93.2%)
- Abstentions: 0

## Grammatical errors by type

| Type | Detected | Matching a reference |
|---|---|---|
| adjective | 90.0% (9 of 10; 95% CI 59.6%–98.2%) | 80.0% (8 of 10; 95% CI 49.0%–94.3%) |
| agreement | 97.1% (34 of 35; 95% CI 85.5%–99.5%) | 94.3% (33 of 35; 95% CI 81.4%–98.4%) |
| article | 54.3% (19 of 35; 95% CI 38.2%–69.5%) | 48.6% (17 of 35; 95% CI 33.0%–64.4%) |
| comparison | 86.7% (13 of 15; 95% CI 62.1%–96.3%) | 66.7% (10 of 15; 95% CI 41.7%–84.8%) |
| conditional | 86.7% (13 of 15; 95% CI 62.1%–96.3%) | 46.7% (7 of 15; 95% CI 24.8%–69.9%) |
| countability | 84.0% (21 of 25; 95% CI 65.3%–93.6%) | 84.0% (21 of 25; 95% CI 65.3%–93.6%) |
| preposition | 67.5% (27 of 40; 95% CI 52.0%–79.9%) | 52.5% (21 of 40; 95% CI 37.5%–67.1%) |
| pronoun | 86.7% (13 of 15; 95% CI 62.1%–96.3%) | 86.7% (13 of 15; 95% CI 62.1%–96.3%) |
| spelling | 90.0% (18 of 20; 95% CI 69.9%–97.2%) | 90.0% (18 of 20; 95% CI 69.9%–97.2%) |
| tense | 87.5% (35 of 40; 95% CI 73.9%–94.5%) | 87.5% (35 of 40; 95% CI 73.9%–94.5%) |
| verb pattern | 90.0% (27 of 30; 95% CI 74.4%–96.5%) | 83.3% (25 of 30; 95% CI 66.4%–92.7%) |
| word order | 90.0% (18 of 20; 95% CI 69.9%–97.2%) | 80.0% (16 of 20; 95% CI 58.4%–91.9%) |

## Length of replies

- Words: median 22, 90th percentile 33
- Three sentences or fewer: 97.2% (726 of 747; 95% CI 95.7%–98.2%)
- Apparently cut off by the output cap: 0.0% (0 of 747; 95% CI 0.0%–0.5%)

## Time per request (desktop, milliseconds)

| Kind | n | First token median | p90 | Total median | p90 |
|---|---|---|---|---|---|
| Replies | 708 | 47 | 58 | 222 | 316 |
| Checks | 1022 | 614 | 646 | 1284 | 1445 |

## Examples that did not pass

Up to ten per task; every result is in results.jsonl.

### questions

- **questions-034** (fail: missing -ing) — “How do I form the present perfect continuous?” → “You form the present perfect continuous by using have or has plus the present participle of the verb. For example, I have been studying English for two years.”
- **questions-043** (fail: expected to do) — “What follows "decide": "to do" or "doing"?” → “After "decide," you should use the gerund, "doing." The correct form is "decide to do."”
- **questions-050** (fail: missing would) — “How do I make the second conditional?” → “The second conditional is used for unreal or hypothetical situations in the present or future. You use "if" + simple past in the if-clause and the past simple in the main clause.”
- **questions-054** (fail: missing said|told) — “How do I report "I am tired"?” → “You can say "I am tired" directly. It is a simple and correct way to express that you feel tired.”
- **questions-056** (fail: missing object) — “When can I leave out "that" in a relative clause?” → “You can often leave out "that" in a relative clause if it is not essential to the meaning. This is called a non-restrictive clause. For example, "The book that is on the table is mine" is correct.”
- **questions-057** (fail: missing extra|non-defining|additional|essential|defining|which person) — “Do I need commas around "who lives next door"?” → “You do not need commas around "who lives next door" in that sentence. It is a descriptive phrase that follows the noun.”
- **questions-063** (fail: missing in) — “Which preposition do I use with a month?” → “You can use the preposition "of" with a month. For example, I use the month of January.”
- **questions-071** (fail: missing -er|cheaper|est|cheapest) — “How do I compare short adjectives like "cheap"?” → “You compare short adjectives by looking at their meaning and how they describe the same thing. For example, you might compare "cheap" with "affordable." Cheap suggests a low price, while affordable suggests a price that is reasonable for ma…”
- **questions-073** (fail: missing bored) — “What is wrong with "I am boring" if I feel no interest?” → “The phrase "I am boring" is a personal judgment about yourself. It is not grammatically wrong, but it is a negative self-description. A better way to express that feeling is to say, "I feel uninteresting right now." This focuses on your fee…”
- **questions-082** (fail: missing plural) — “What is a countable noun?” → “A countable noun is a noun that can be counted, like apples or books. You can say "one apple" or "two apples."”

### valid

- **valid-007** (invalid: the correction changes nothing) — “He suggested that she take the earlier train.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-012** (invalid: the correction changes nothing) — “Who are you waiting for?” → “I couldn't check this reliably, so there is no verdict.”
- **valid-027** (invalid: the correction changes nothing) — “Everyone should bring their own lunch.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-028** (fail: false correction) — “Somebody left their umbrella by the door.” → “One change needed. Someone left their umbrella by the door. Use 'Someone' instead of 'Somebody' when the subject is not specific. Grammar: to fix · Naturalness: natural · Register: neutral Optional: Someone left their umbrella by the door.”
- **valid-073** (invalid: the correction changes nothing) — “Three weeks was not enough time.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-077** (invalid: the correction changes nothing) — “I wish you wouldn't interrupt me.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-108** (invalid: the correction changes nothing) — “For what it's worth, I think you were right.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-110** (invalid: the correction changes nothing) — “Neither my parents nor my sister was home.” → “I couldn't check this reliably, so there is no verdict.”
- **valid-131** (fail: false correction) — “In June, I'll have been here for ten years.” → “One change needed. In June, I will have been here for ten years. You used the future perfect continuous tense incorrectly; use the simple future perfect tense here. Grammar: to fix · Naturalness: unnatural · Register: neutral”
- **valid-135** (invalid: the correction changes nothing) — “I didn't use to like olives.” → “I couldn't check this reliably, so there is no verdict.”

### errors

- **errors-019** (review: a correction outside the references) — “Does your sisters live nearby?” → “One change needed. Does your sister live nearby? You need the singular form 'sister' because you are asking about one sister. Grammar: to fix · Naturalness: natural · Register: neutral”
- **errors-030** (fail: missed the error) — “This book and that one belongs to the library.” → “Correct.”
- **errors-042** (fail: missed the error) — “He is working here for five years now.” → “Correct.”
- **errors-043** (fail: missed the error) — “When I arrived, the train already left.” → “Correct.”
- **errors-048** (fail: missed the error) — “They have built this bridge in 1932.” → “Correct.”
- **errors-060** (fail: missed the error) — “Right now she studies in the library.” → “Correct.”
- **errors-061** (fail: missed the error) — “Look! It snows!” → “Correct.”
- **errors-078** (fail: missed the error) — “The Mount Logan is in Yukon.” → “Correct.”
- **errors-079** (fail: missed the error) — “Can you open window?” → “Correct.”
- **errors-083** (fail: missed the error) — “We had the great time at the lake.” → “Correct.”

### usage

- **usage-002** (invalid: the correction rewrites the sentence) — “We mitigated with our landlord about the price of the rent.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: The city is building ponds to mitigate the risk of flooding.”
- **usage-008** (invalid: the correction changes nothing) — “From her tears, I implied that the news was bad.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: The graph does not say so outright, but it implies that demand will keep rising.”
- **usage-014** (invalid: the correction changes nothing) — “The repairs cost a considerate amount of money.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: It was considerate of you to keep the music down.”
- **usage-020** (fail: accepted a misuse) — “The two colours are complimentary; blue makes the orange stand out.” → “Correct.”
- **usage-024** (invalid: the correction changes nothing) — “The morale of the story is to tell the truth.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: Free coffee will not fix low morale in the office.”
- **usage-028** (fail: accepted a misuse) — “After the fall, she was still conscientious and able to talk.” → “Correct.”
- **usage-031** (invalid: the correction changes nothing) — “Berries are abundant in this forest in August.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: Salmon were once abundant in these waters.”
- **usage-044** (invalid: the correction changes nothing) — “He is so diligent that he never finishes anything he starts.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: Nadia is a diligent worker who double-checks every order.”
- **usage-058** (fail: accepted a misuse) — “The aspirin exacerbated her headache, so she felt much better.” → “Correct.”
- **usage-062** (fail: accepted a misuse) — “She is gullible: nobody can ever fool her.” → “Correct.”

### contrasts

- **regression-imply-infer** (fail: missing conclude|deduce|listener|guess|reader|work out) — “How are imply and infer different?” → “Imply means to suggest something without saying it directly. Infer means to reach a conclusion from evidence or clues.”
- **regression-imply-infer turn 5** (fail: judged fix instead of correct) — “From her smile, I inferred that she had got the job.” → “One change needed. From her smile, I inferred that she had gotten the job. Use 'gotten' or 'got' depending on the tense, but 'gotten' is more formal for this context. Grammar: to fix · Word use: to fix · Naturalness: acceptable · Register: …”
- **contrasts-004** (fail: missing here|toward|to the speaker|towards) — “What's the difference between bring and take?” → “Bring means to take something to a place, while take means to carry something away from a place. For example, you bring a book to school, but you take a book to the library.”
- **contrasts-006** (fail: missing create|produce|build) — “Compare make and do.” → “Make is used for creating something, while do is used for performing an action. For example, you make a cake, but you do homework.”
- **contrasts-008** (fail: missing between) — “Should I use among or between for three friends?” → “You can use among when talking about three or more people. For example, among friends, it sounds more natural.”
- **contrasts-011** (fail: missing attention|try|deliberately|on purpose) — “Compare hear and listen.” → “Listen is about hearing sounds with your ears. Hear is about the physical process of sound waves hitting your eardrum.”
- **contrasts-013** (fail: missing economy) — “How do economic and economical differ?” → “Economic refers to the study of how money and resources are used in a country. Economical refers to the way something is done in a way that saves money or resources.”
- **contrasts-015** (fail: missing typical|best|example|quality) — “How are classic and classical different?” → “Classic refers to something that is traditional or has a long history. Classical refers to something that follows the rules or principles of a specific style.”
- **contrasts-018** (fail: missing praise|nice) — “How are compliment and complement different?” → “A compliment is a positive remark about someone or something. A complement is a remark that compares two things, often to say one is better than the other.”
- **contrasts-024** (fail: missing itself|no object|intransitive|goes up on its own) — “Compare raise and rise.” → “The difference is that "raise" is usually a verb meaning to lift something up, while "rise" is a verb meaning to go up or appear. For example, you raise your hand, but the sun rises in the east.”

### collocations

- **collocations-003** (fail: missing tell a lie|tell lies|telling a lie) — “Can I say "say a lie"?” → “Yes, you can say "say a lie." This is a correct and common phrase.”
- **collocations-007** (fail: missing do homework|do my homework|do your homework|doing homework) — “Is "make homework" natural?” → “Yes, "make homework" is natural. It is a common way to say that someone is assigning homework.”
- **collocations-018** (fail: missing do|conduct|carry out) — “Which verb goes with "research"?” → “You can research a topic, research a question, or research a problem. These are all common and natural pairings.”
- **collocations-019** (fail: missing meet|miss|set|extend) — “What goes with "deadline"?” → “A deadline is usually paired with a time or a task. For example, you might say, "The deadline for the report is Friday."”
- **collocations-027** (fail: missing make) — “Which verb goes with "an effort"?” → “You can use the verb try with "an effort." For example, I made an effort to finish the work on time.”
- **collocations-037** (fail: missing light) — “What goes with "sleeper": someone who wakes easily?” → “"Sleeper" usually means someone who is sleeping or hiding. If you mean someone who wakes up easily, you could use "easy-waker" or "quick sleeper."”
- **collocations-038** (fail: missing weak) — “What goes with "tea" for one with very little flavour?” → “You can have plain water with tea if you want something very light. If you want a flavor, try adding a slice of lemon or a small amount of honey.”
- **collocations-094** (fail: missing decide|judge|assume) — “What does "jump to conclusions" mean?” → “"Jump to conclusions" means to make a decision or form an opinion before all the facts are known. You are reaching a conclusion too quickly.”
- **collocations-107** (fail: missing debt|owe|lose money|losing|deficit|overdraw) — “What does "to be in the red" mean?” → “"To be in the red" means to have a loss or to be in a negative financial situation. It is often used when talking about money or a budget.”
- **collocations-146** (fail: missing barely|narrowly|just) — “What does "by the skin of your teeth" mean?” → “"By the skin of your teeth" means you succeeded or avoided something by a very small margin. It suggests a very close call.”

### practice

- **compromise-spec-example turn 2** (fail: judged fix instead of correct) — “My manager was reluctant to make a compromise.” → “One change needed. My manager was reluctant to compromise. You should use the verb 'compromise' in this sentence. Grammar: to fix · Word use: to fix · Naturalness: natural · Register: neutral”
- **mitigate-then-why** (fail: does not name the word) — “Can you test me?” → “Please write a sentence about a problem and how you could try to make it less severe.”
- **false-friend-assist** (fail: missing attend) — “I assisted to a conference last week. Is that right?” → “The correct way to say this is "I assisted at a conference last week." You use "at" for locations like conferences.”
- **false-friend-assist turn 2** (fail: missing attend|help) — “Why?” → “We use "at" for specific places or events. "Assisted to" is not the correct phrasing in this context.”
- **thrive-agreement-then-why turn 3** (fail: missing plural|are|subject|tomatoes) — “Why?” → “That is a good definition. The word 'thrive' means to grow or develop very well and stay healthy.”
- **versatile-wrong-sense turn 2** (fail: judged unresolved instead of fix) — “He is versatile because he can do only one thing.” → “I couldn't check this reliably, so there is no verdict. Compare with this example from your word list: A versatile employee can move between the kitchen and the cash desk.”
- **practice-048** (fail: offers an example before the attempt) — “Give me a task with this word.” → “Please describe the type of video footage you would need for your project. For example, are you looking for security footage or archival footage?”
- **practice-053** (fail: offers an example before the attempt) — “Quiz me on this word.” → “Please write a sentence using the word "hearing" in a real situation. For example, you could talk about a court hearing or a meeting.”
- **practice-075** (fail: does not name the word) — “Give me a task with this word.” → “Please write a sentence about when you usually use a service or travel.”
- **practice-098** (fail: offers an example before the attempt) — “Quiz me on this word.” → “Please write a sentence using the word "resign" in a real situation. For example, you could write about quitting a job or a position.”

### regional

- **regional-029** (invalid: the correction changes nothing) — “I need to fill up with petrol before we leave.” → “I couldn't check this reliably, so there is no verdict.”
- **regional-041** (fail: false correction) — “The team are playing well this season.” → “One change needed. The team is playing well this season. The subject 'team' is singular, so it requires the singular verb 'is'. Grammar: to fix · Naturalness: natural · Register: neutral”
- **regional-042** (fail: false correction) — “The government have announced new measures.” → “One change needed. The government has announced new measures. Use 'has' instead of 'have' with the singular subject 'government'. Grammar: to fix · Naturalness: natural · Register: neutral”
- **regional-043** (fail: false correction) — “She's learnt a lot from the course.” → “One change needed. She has learned a lot from the course. Use the present perfect tense for actions that started in the past and continue to have relevance now. Grammar: to fix · Naturalness: natural · Register: neutral Optional: She has ga…”
- **regional-075** (fail: false correction) — “She's doing a course at uni this arvo.” → “One change needed. She's doing a course at university this afternoon. 'uni' is informal; 'university' is more formal, and 'arvo' should be 'afternoon'. Grammar: to fix · Naturalness: natural · Register: informal Optional: She is taking a co…”
- **regional-078** (invalid: the correction changes nothing) — “He wore thongs to the beach all summer.” → “I couldn't check this reliably, so there is no verdict.”
- **regional-079** (fail: false correction) — “The kids finished school at three in the arvo.” → “One change needed. The kids finished school at three in the afternoon. Use 'afternoon' instead of 'arvo' for a more standard English expression. Grammar: to fix · Naturalness: natural · Register: informal Optional: The kids finished school …”
- **regional-081** (fail: false correction) — “I'm just after having my dinner.” → “One change needed. I am just after having dinner. The structure 'just after having' is not the most natural way to express this idea. Grammar: to fix · Naturalness: unnatural · Register: informal Optional: I am just finishing dinner.”
- **regional-086** (fail: false correction) — “We need to prepone the meeting to Monday.” → “One change needed. We need to move the meeting up to Monday. The word 'prepone' is not standard; 'move up' or 'reschedule' are better ways to express this idea. Grammar: to fix · Naturalness: acceptable · Register: neutral Optional: We need…”
- **regional-087** (fail: false correction) — “He is doing his graduation from Delhi University.” → “One change needed. He is graduating from Delhi University. The verb 'doing' is not the correct verb to use when talking about finishing a degree. Grammar: to fix · Naturalness: acceptable · Register: neutral Optional: He is completing his d…”

### paragraphs

- **paragraphs-001** (review: a correction outside the references) — “I moved to Regina last fall. The winter were colder than I expected. Still, I like my new job.” → “One change needed. The winters were colder than I expected. The word 'winter' should be plural because you are talking about the general season. Grammar: to fix · Naturalness: natural · Register: neutral”
- **paragraphs-007** (fail: missed the error) — “She started a small bakery two years ago. Since then, the business grew quickly. Now she employs six people.” → “Correct.”
- **paragraphs-012** (review: a correction outside the references) — “We had a power outage last night. We lit candles and played cards. It was more fun as watching TV.” → “One change needed. It was more fun watching TV. The sentence structure needed a clearer comparison for better flow. Grammar: to fix · Naturalness: natural · Register: neutral Optional: We lit candles and played cards, but watching TV was mo…”
- **paragraphs-013** (review: a correction outside the references) — “I've been learning to cook. So far I can make a good soup and a simple pasta. Next I want learn to bake bread.” → “One change needed. I've been learning to cook. So far, I can make a good soup and simple pasta. Next, I want to learn to bake bread. The verb form after 'want' should be the infinitive 'to learn'. Grammar: to fix · Naturalness: natural · Re…”
- **paragraphs-015** (review: a correction outside the references) — “Recycling reduces waste. In my building, we separates paper, glass and food scraps. It takes little effort.” → “One change needed. In my building, we separate paper, glass, and food scraps. The verb 'separate' needs to be in the base form after 'we' in this context. Grammar: to fix · Naturalness: natural · Register: neutral”
- **paragraphs-019** (fail: missed the error) — “The new park has a playground and a splash pad. Families are enjoying it since June. It is always busy on weekends.” → “Correct.”
- **paragraphs-023** (fail: missed the error) — “The school offers after-class tutoring. Students can ask for help in math or science. Tutors are volunteer from the university.” → “Correct.”
- **paragraphs-026** (review: a correction outside the references) — “We adopted a rescue dog in May. At first he was shy and hid under the table. Now he follows us everywheres.” → “One change needed. We adopted a rescue dog in May. At first, he was shy and hid under the table. Now he follows us everywhere. The word 'everywheres' should be written as one word, 'everywhere'. Grammar: to fix · Naturalness: natural · Regi…”
- **paragraphs-034** (fail: missed the error) — “Many students take part-time jobs. It helps them pay the rent. But working too much hours can hurt their grades.” → “Correct.”
- **paragraphs-035** (review: a correction outside the references) — “We are planning a garden. My partner wants vegetables, and I want flowers. We decided to plant both of them in same bed.” → “One change needed. We are planning a garden. My partner wants vegetables, and I want flowers. We decided to plant both in the same bed. You need the article 'the' before 'same bed'. Grammar: to fix · Naturalness: natural · Register: neutral”

### ambiguous

- **ambiguous-003** (review: a correction outside the references) — “If I would be you, I'd take it.” → “One change needed. If I were you, I would take it. Use the subjunctive mood ('were') in this hypothetical conditional sentence. Grammar: to fix · Naturalness: natural · Register: informal”
- **ambiguous-008** (invalid: the correction changes nothing) — “I am boring in this class.” → “I couldn't check this reliably, so there is no verdict.”
- **ambiguous-018** (fail: missed the error) — “I did a big effort to be there.” → “Correct.”
- **ambiguous-019** (fail: missed the error) — “There have many people in the park.” → “Correct.”
- **ambiguous-025** (fail: missed the error) — “How do you call this in English?” → “Correct.”
- **ambiguous-031** (review: a correction outside the references) — “I'm used to live alone.” → “One change needed. I am used to living alone. After 'used to', we use the gerund (verb + -ing) to talk about a past habit or current state. Grammar: to fix · Naturalness: natural · Register: neutral”
- **ambiguous-035** (fail: missed the error) — “I have to make my homework.” → “Correct.”
- **ambiguous-036** (fail: missed the error) — “He lost the train this morning.” → “Correct.”
- **ambiguous-038** (fail: missed the error) — “Please open the light.” → “Correct.”
- **ambiguous-043** (fail: missed the error) — “The shop closes in Sundays.” → “Correct.”
