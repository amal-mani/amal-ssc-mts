#!/usr/bin/env python3
"""Syllabus coverage check for the MTS Study app.
Run: python3 tools/check_syllabus.py   (prints SYLLABUS OK, or MISSING with every part that has no class; exit 1 when something is missing)

It compares the SSC MTS syllabus (MTS & Havaldar 2025 notice, paras 14.6.1-14.6.4, plus the GA areas named in earlier
MTS notices and the extra topics Amal asked for) with the class titles in data/schedule.json.
Each part lists words that a class title must contain (a regular expression, matched without case).
To close a gap, add a class to data/schedule.json whose title names that part (see tools/check_schedule.py for the rules),
or, if a class already covers it under another name, add that name to the part's pattern here.
Use --json for a machine-readable list of the missing parts.
"""
import json, re, sys, os
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
SYLLABUS = [
 # 14.6.1 Numerical and Mathematical Ability
 ('Quant', 'Integers and whole numbers, relationship between numbers', r'number system|types of numbers'),
 ('Quant', 'LCM and HCF', r'lcm|hcf'),
 ('Quant', 'Decimals and fractions', r'basic calculation|decimal|fraction'),
 ('Quant', 'Fundamental arithmetic operations and BODMAS', r'simplification|bodmas'),
 ('Quant', 'Percentage', r'percentage'),
 ('Quant', 'Ratio and proportion, direct and inverse proportion', r'ratio'),
 ('Quant', 'Work and time', r'time and work|work and time'),
 ('Quant', 'Averages', r'average'),
 ('Quant', 'Simple interest', r'simple interest'),
 ('Quant', 'Compound interest', r'compound interest'),
 ('Quant', 'Profit and loss', r'profit'),
 ('Quant', 'Discount', r'discount'),
 ('Quant', 'Area and perimeter of basic figures', r'area and perimeter|perimeter'),
 ('Quant', '2D and 3D shapes (mensuration)', r'2d|3d|mensuration'),
 ('Quant', 'Distance and time', r'speed|distance'),
 ('Quant', 'Lines and angles', r'lines?,? (and )?angles'),
 ('Quant', 'Interpretation of simple graphs and data', r'data interpretation|graphs?'),
 ('Quant', 'Squares and square roots', r'square roots?'),
 ('Quant', 'Divisibility rules', r'divisib'),
 # 14.6.2 Reasoning Ability and Problem Solving
 ('Reasoning', 'Alpha-numeric series', r'series'),
 ('Reasoning', 'Coding and decoding', r'coding'),
 ('Reasoning', 'Analogy', r'analogy'),
 ('Reasoning', 'Following directions', r'direction'),
 ('Reasoning', 'Similarities and differences (odd one out)', r'odd one out|similarit'),
 ('Reasoning', 'Jumbling (word order, dictionary order)', r'jumbl|word order|dictionary order'),
 ('Reasoning', 'Problem solving and analysis (ranking, seating, Venn, syllogism)', r'ranking|seating|venn|syllogism'),
 ('Reasoning', 'Non-verbal reasoning based on diagrams', r'non-verbal|mirror|paper|counting of figures|cubes|dice|figure series'),
 ('Reasoning', 'Age calculations', r'\bage problems?|\bages\b'),
 ('Reasoning', 'Calendar', r'calendar'),
 ('Reasoning', 'Clock', r'clock'),
 ('Reasoning', 'Blood relation', r'blood relation'),
 ('Reasoning', 'Mathematical operations and missing number', r'mathematical operations|missing number'),
 # 14.6.4 English Language and Comprehension
 ('English', 'Grammar: tenses', r'tense'),
 ('English', 'Grammar: nouns and pronouns', r'noun'),
 ('English', 'Grammar: adjectives and adverbs', r'adjective|adverb'),
 ('English', 'Grammar: verbs and subject-verb agreement', r'verb'),
 ('English', 'Grammar: articles', r'article'),
 ('English', 'Grammar: prepositions', r'preposition'),
 ('English', 'Grammar: conjunctions', r'conjunction'),
 ('English', 'Active and passive voice', r'active|passive'),
 ('English', 'Direct and indirect speech', r'reported speech|narration|direct'),
 ('English', 'Spot the error', r'error'),
 ('English', 'Sentence improvement', r'sentence improvement'),
 ('English', 'Synonyms', r'synonym'),
 ('English', 'Antonyms', r'antonym'),
 ('English', 'Spelling, misspelt words', r'spelling'),
 ('English', 'Idioms and phrases', r'idiom'),
 ('English', 'One word substitution', r'one word'),
 ('English', 'Sentence structure: shuffling of sentences and parts', r'rearrange|shuffl|jumble'),
 ('English', 'Cloze passage', r'cloze'),
 ('English', 'Reading comprehension', r'comprehension'),
 # 14.6.3 General Awareness: Social Studies (History, Geography, Art and Culture, Civics, Economics),
 # General Science and Environmental Studies up to 10th standard
 ('GA', 'Ancient Indian history', r'stone age|indus|vedic|maurya|gupta'),
 ('GA', 'Medieval Indian history', r'sultanate|mughal|vijayanagara|marathas'),
 ('GA', 'Modern Indian history and freedom movement', r'british|1857|inc |1925-1947'),
 ('GA', 'Indian geography: physical features', r'mountains|plateau|plains'),
 ('GA', 'Indian geography: rivers', r'rivers'),
 ('GA', 'Indian geography: soils, forests, crops, monsoon', r'soils|forests|crops|monsoon'),
 ('GA', 'World geography and neighbouring countries', r'world geography|countries next to india|neighbo'),
 ('GA', 'Solar system', r'solar system'),
 ('GA', 'Art and culture: dances, music, festivals', r'dance|music|festival'),
 ('GA', 'Art and culture: temples and monuments', r'temple|monument'),
 ('GA', 'Civics: Constitution and polity', r'polity|constitution|preamble|parts'),
 ('GA', 'Economics: national income, banking, inflation, Budget', r'econom|national income|banking|inflation|budget'),
 ('GA', 'Physics', r'motion|energy|light|electricity|sound|magnetism|gravitation'),
 ('GA', 'Physics: heat and temperature', r'heat'),
 ('GA', 'Chemistry', r'atom|periodic|organic|metal'),
 ('GA', 'Chemistry: acids, bases and salts', r'acids?'),
 ('GA', 'Biology', r'cell|plant|animal|human|system'),
 ('GA', 'Environment and ecology', r'environment|ecolog'),
 ('GA', 'Science and technology, space and defence research (earlier MTS notices: scientific research)', r'science and technology|space|isro|satellite'),
 ('GA', 'Sports', r'sports'),
 ('GA', 'Books and authors', r'books'),
 ('GA', 'Awards and honours', r'award'),
 ('GA', 'Important days', r'important days'),
 ('GA', 'Census and basic facts of India', r'census|basic facts of india'),
 ('GA', 'Dams and projects', r'dams'),
 ('CA', 'Current affairs (monthly classes)', r'^(january|february|march|april|may|june|july|august|september|october|november|december) 20\d\d$'),
 # topics Amal asked for (questions he has seen in SSC papers)
 ('Asked by Amal', 'Computer basics', r'computer'),
 ('Asked by Amal', 'Government schemes and funds', r'scheme'),
 ('Asked by Amal', 'Governors and Chief Ministers', r'governors'),
 ('Asked by Amal', 'Union ministers and ministries', r'ministers'),
 ('Asked by Amal', 'New criminal laws', r'criminal laws'),
 ('Asked by Amal', 'Government targets and Budget figures', r'targets'),
 ('Asked by Amal', 'Who inaugurated what', r'inaugurat'),
]
L = json.load(open(os.path.join(R, 'data/schedule.json'), encoding='utf-8'))['lessons']
titles = [l['title'].lower() for l in L if l.get('subject') != 'Mock']
missing = [(a, p) for a, p, rx in SYLLABUS if not any(re.search(rx, t) for t in titles)]
if '--json' in sys.argv:
    print(json.dumps([{'area': a, 'part': p} for a, p in missing], indent=1)); sys.exit(1 if missing else 0)
print(f'{len(SYLLABUS)} syllabus parts checked against {len(titles)} classes')
if missing:
    print('MISSING (no class yet):', *[f'{a}: {p}' for a, p in missing], sep='\n  '); sys.exit(1)
print('SYLLABUS OK')
