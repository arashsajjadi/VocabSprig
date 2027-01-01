"""Inflected forms for generated entries, in the order the exercise builder expects.

For verbs that order is third person, past, past participle if different, -ing. Regular forms are built
here; irregular verbs come from this table. Where a spelling choice is open (stopped or stoped, learned or
learnt), the forms the model used decide.
"""

from __future__ import annotations

# base: (past, participle)
_IRREGULAR = """
arise arose arisen; awake awoke awoken; bear bore borne; beat beat beaten; become became become;
begin began begun; behold beheld beheld; bend bent bent; bet bet bet; bid bid bid; bind bound bound;
bite bit bitten; bleed bled bled; blow blew blown; break broke broken; breed bred bred;
bring brought brought; broadcast broadcast broadcast; build built built; burst burst burst;
buy bought bought; cast cast cast; catch caught caught; choose chose chosen; cling clung clung;
come came come; cost cost cost; creep crept crept; cut cut cut; deal dealt dealt; dig dug dug;
do did done; draw drew drawn; drink drank drunk; drive drove driven; eat ate eaten; fall fell fallen;
feed fed fed; feel felt felt; fight fought fought; find found found; flee fled fled; fling flung flung;
fly flew flown; forbid forbade forbidden; forecast forecast forecast; foresee foresaw foreseen;
forget forgot forgotten; forgive forgave forgiven; freeze froze frozen; get got gotten; give gave given;
go went gone; grind ground ground; grow grew grown; hang hung hung; have had had; hear heard heard;
hide hid hidden; hit hit hit; hold held held; hurt hurt hurt; keep kept kept; kneel knelt knelt;
know knew known; lay laid laid; lead led led; leave left left; lend lent lent; let let let; lie lay lain;
light lit lit; lose lost lost; make made made; mean meant meant; meet met met; mislead misled misled;
mistake mistook mistaken; offset offset offset; outdo outdid outdone; outgrow outgrew outgrown;
overcome overcame overcome; overdo overdid overdone; overhang overhung overhung; overhear overheard overheard;
override overrode overridden; overrun overran overrun; oversee oversaw overseen; overshoot overshot overshot;
oversleep overslept overslept; overtake overtook overtaken; overthrow overthrew overthrown; pay paid paid;
put put put; quit quit quit; read read read; rebuild rebuilt rebuilt; redo redid redone; remake remade remade;
repay repaid repaid; reset reset reset; retell retold retold; rewrite rewrote rewritten; ride rode ridden;
ring rang rung; rise rose risen; run ran run; say said said; see saw seen; seek sought sought;
sell sold sold; send sent sent; set set set; sew sewed sewn; shake shook shaken; shear sheared shorn;
shed shed shed; shine shone shone; shoot shot shot; show showed shown; shrink shrank shrunk; shut shut shut;
sing sang sung; sink sank sunk; sit sat sat; slay slew slain; sleep slept slept; slide slid slid;
sling slung slung; sow sowed sown; speak spoke spoken; speed sped sped; spend spent spent; spin spun spun;
spit spat spat; split split split; spread spread spread; spring sprang sprung; stand stood stood;
steal stole stolen; stick stuck stuck; sting stung stung; stink stank stunk; stride strode stridden;
strike struck struck; string strung strung; strive strove striven; swear swore sworn; sweep swept swept;
swell swelled swollen; swim swam swum; swing swung swung; take took taken; teach taught taught;
tear tore torn; tell told told; think thought thought; throw threw thrown; thrust thrust thrust;
tread trod trodden; undergo underwent undergone; underlie underlay underlain; understand understood understood;
undertake undertook undertaken; undo undid undone; unwind unwound unwound; uphold upheld upheld;
upset upset upset; wake woke woken; wear wore worn; weave wove woven; weep wept wept; win won won;
wind wound wound; withdraw withdrew withdrawn; withhold withheld withheld; withstand withstood withstood;
wring wrung wrung; write wrote written
"""
IRREGULAR = {
    base: (past, participle)
    for base, past, participle in (item.split() for item in _IRREGULAR.replace("\n", " ").split(";"))
}
VOWELS = "aeiou"


def _s(word: str) -> str:
    if word.endswith(("s", "x", "z", "ch", "sh")) or word in ("go", "do"):
        return word + "es"
    if len(word) > 1 and word.endswith("y") and word[-2] not in VOWELS:
        return word[:-1] + "ies"
    return word + "s"


def _ed(word: str) -> list[str]:
    """Regular past spellings, the usual one first."""
    if word.endswith("e"):
        return [word + "d"]
    if len(word) > 1 and word.endswith("y") and word[-2] not in VOWELS:
        return [word[:-1] + "ied"]
    if word.endswith("ic"):
        return [word + "ked"]
    plain = [word + "ed"]
    if len(word) > 2 and word[-1] not in VOWELS + "wxy" and word[-2] in VOWELS and word[-3] not in VOWELS:
        doubled = word + word[-1] + "ed"
        # One syllable doubles (stop, plan); longer words only when stress falls last, which the model shows.
        vowel_groups = sum(1 for i, c in enumerate(word) if c in VOWELS and (i == 0 or word[i - 1] not in VOWELS))
        return [doubled, *plain] if vowel_groups == 1 else [*plain, doubled]
    return plain


def _ing(past: str, word: str) -> str:
    if word.endswith("ie"):
        return word[:-2] + "ying"
    if word.endswith("e") and not word.endswith(("ee", "oe", "ye")) and word != "be":
        return word[:-1] + "ing"
    if past.endswith(word[-1] * 2 + "ed") and not word.endswith(word[-1] * 2):
        return word + word[-1] + "ing"
    if word.endswith("ic"):
        return word + "king"
    return word + "ing"


def _pick(options: list[str], used: set[str]) -> str:
    return next((o for o in options if o in used), options[0])


def verb(base: str, used: set[str]) -> list[str]:
    """Third person, past, participle if different, -ing of a verb or of a verb phrase's first word."""
    head, _, rest = base.partition(" ")
    if head in IRREGULAR:
        past, participle = IRREGULAR[head]
        regular = _ed(head)[0]
        past = regular if regular in used and past not in used else past
        participle = regular if regular in used and participle not in used else participle
    else:
        past = participle = _pick(_ed(head), used)
    doubled = head + head[-1] + "ing"
    ing = doubled if doubled in used else _ing(past, head)
    forms = [_s(head), past] + ([participle] if participle != past else []) + [ing]
    return [f"{f} {rest}" if rest else f for f in dict.fromkeys(forms)]


def plural(noun: str, used: set[str], listed: set[str]) -> list[str]:
    head, sep, last = noun.rpartition(" ")
    options = [_s(last)] + sorted(f for f in listed if f != last)
    chosen = next((o for o in options if (head + sep + o) in used), options[0])
    return [head + sep + chosen]


def comparison(adjective: str, used: set[str]) -> list[str]:
    """Comparative and superlative, only where the model used one."""
    stems = [adjective + "er", adjective + "est", adjective[:-1] + "er" if adjective.endswith("e") else "",
             adjective[:-1] + "est" if adjective.endswith("e") else ""]
    if adjective.endswith("y"):
        stems += [adjective[:-1] + "ier", adjective[:-1] + "iest"]
    return [f for f in dict.fromkeys(stems) if f and f in used]
