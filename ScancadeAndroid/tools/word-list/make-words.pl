# Makes app/src/main/assets/words.txt, the words Scancade knows when it reads a title.
#
#   perl make-words.pl <folder with the downloaded lists>
#
# The lists aren't kept in this repository. Download them into one folder, with these names:
#   en.txt   github.com/wolfgarbe/SymSpell           SymSpell/frequency_dictionary_en_82_765.txt     MIT
#   es.txt   github.com/hermitdave/FrequencyWords    content/2018/es/es_50k.txt                      CC BY-SA 4.0
#   fil.txt  github.com/LuminosoInsight/wordfreq     wordfreq/data/small_fil.msgpack.gz, unpacked to
#            "word number" lines, the number being how far down the list its group is                 CC BY-SA 4.0
# title-words.txt, cebuano-words.txt and american-words.txt, beside this script, were written for Scancade.
#
# Every line of words.txt is a word, how common it is (3 to 8, ten times as common for each step), the
# languages it belongs to (e English, f Filipino, c Cebuano, s Spanish) and t if it is common in titles.
# The lines are in the order of the words without their accents, so that the app can look words up.
use strict; use warnings; use utf8;
use File::Basename; use Unicode::Normalize;
binmode STDOUT, ':utf8';
my $lists = shift or die "Which folder are the lists in?\n";
my $here = dirname(__FILE__);
my (%common, %langs, %title);

sub lines_of { my $f = shift; open my $in, '<:utf8', $f or die "$f: $!\n"; my @l = <$in>; chomp @l; s/^\x{feff}//, s/\r$// for @l; @l }
sub plain { my $w = NFD(shift); $w =~ s/\pM//g; $w }
# One- and two-letter "words" in these lists are mostly initials and pieces of others.
my %short = map { $_ => 1 } qw(a i o y e of to in on at by an or is it my we he no up us do go if so as be am pm me ng sa na ay ni si ka ko mo de la el en un al se su ug og ra pa ba);
sub add {
    my ($word, $zipf, $lang) = @_;
    $word =~ tr/\x{2019}/'/;
    return unless $word =~ /^\p{Ll}+(?:-\p{Ll}+)*$/ && length($word) <= 24 && (length($word) > 2 || $short{$word});
    return if plain($word) =~ /[^a-z-]/ || $word =~ /(.)\1\1/;
    my $level = $zipf < 3 ? 3 : $zipf > 8 ? 8 : int($zipf + 0.5);
    $common{$word} = $level if ($common{$word} // 0) < $level;
    $langs{$word}{$lang} = 1;
}

my @en = map { [split] } lines_of("$lists/en.txt");
add($_->[0], log($_->[1]) / log(10) - 3, 'e') for grep { $_->[1] >= 700_000 } @en;
for (lines_of("$lists/fil.txt")) { my ($w, $n) = split; add($w, 9 - $n / 100, 'f') }
for (lines_of("$here/american-words.txt")) {
    next if /^#/; my ($british, $american) = split;
    my $level = $common{$british} or die "$british isn't in the list\n";
    add($american, $level, 'e');
}
my @es = map { [split] } lines_of("$lists/es.txt");
my $all = 0; $all += $_->[1] for @es;
add($_->[0], log($_->[1] / $all) / log(10) + 9, 's') for @es[0 .. 5999];
for (lines_of("$here/cebuano-words.txt")) { next if /^#/; my ($level, $words) = /^(\d): (.*)/ or next; add($_, $level, 'c') for split ' ', $words }
for (lines_of("$here/title-words.txt")) {
    next if /^#/; my ($lang, $words) = /^(\w+): (.*)/ or next;
    my $letter = { en => 'e', fil => 'f', ceb => 'c', es => 's' }->{$lang} or die "Which language is $lang?\n";
    for (split ' ', $words) { add($_, 3.5, $letter); $title{$_} = 1 }
}

# Of words that differ only in their accents, the most common stays: "esta" and "está" look the same to a reader.
# It belongs to the languages of all of them.
my (%best, %bestLangs, %bestTitle);
for my $w (keys %common) {
    my $p = plain($w);
    $bestLangs{$p}{$_} = 1 for keys %{$langs{$w}};
    $bestTitle{$p} = 1 if $title{$w};
    if (!defined $best{$p} || $common{$w} > $common{$best{$p}} || ($common{$w} == $common{$best{$p}} && $w lt $best{$p})) { $best{$p} = $w }
}
open my $out, '>:raw:utf8', "$here/../../app/src/main/assets/words.txt" or die $!;
for my $p (sort keys %best) {
    my $w = $best{$p};
    print $out $w, $common{$w}, join('', sort keys %{$bestLangs{$p}}), ($bestTitle{$p} ? 't' : ''), "\n";
}
print scalar(keys %best), " words\n";
