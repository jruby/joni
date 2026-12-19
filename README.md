joni
====

[![Maven Central](https://img.shields.io/maven-central/v/org.jruby.joni/joni)](https://central.sonatype.com/artifact/org.jruby.joni/joni)
[![Build Status](https://github.com/jruby/joni/actions/workflows/maven.yml/badge.svg)](https://github.com/jruby/joni/actions/workflows/maven.yml)

Java port of [Oniguruma](https://github.com/kkos/oniguruma) regexp library

## Usage

### Imports

```java
import org.jcodings.specific.UTF8Encoding;
import org.joni.Matcher;
import org.joni.Option;
import org.joni.Regex;
```

### Matching

```java
byte[] pattern = "a*".getBytes();
byte[] str = "aaa".getBytes();

Regex regex = new Regex(pattern, 0, pattern.length, Option.NONE, UTF8Encoding.INSTANCE);
Matcher matcher = regex.matcher(str);
int result = matcher.search(0, str.length, Option.DEFAULT);
```

### Using captures

```java
byte[] pattern = "(a*)".getBytes();
byte[] str = "aaa".getBytes();

Regex regex = new Regex(pattern, 0, pattern.length, Option.NONE, UTF8Encoding.INSTANCE);
Matcher matcher = regex.matcher(str);
int result = matcher.search(0, str.length, Option.DEFAULT);
if (result != -1) {
    Region region = matcher.getEagerRegion();
}
```

### Using named captures

```java
byte[] pattern = "(?<name>a*)".getBytes();
byte[] str = "aaa".getBytes();

Regex regex = new Regex(pattern, 0, pattern.length, Option.NONE, UTF8Encoding.INSTANCE);
Matcher matcher = regex.matcher(str);
int result = matcher.search(0, str.length, Option.DEFAULT);
if (result != -1) {
    Region region = matcher.getEagerRegion();
    for (Iterator<NameEntry> entry = regex.namedBackrefIterator(); entry.hasNext();) {
        NameEntry e = entry.next();
        int number = e.getBackRefs()[0]; // can have many refs per name
        // int begin = region.beg[number];
        // int end = region.end[number];
    }
}
```

### Match memoization

`Regex.supportsMatchMemoization()` reports whether the compiled pattern has an
eligible site for caching failed branches in this version of Joni. A literal
with no cache sites returns `false`. Compilation options can change which
instructions the pattern uses and therefore affect eligibility.

During matching, the VM also checks the execution mode, matcher options,
compiled program size, and input range. For example, `Option.FIND_LONGEST`
disables the cache for that operation. The VM waits for enough backtracking
before allocating the cache.
The required storage grows with the input slice size and the number of cache
sites. If the storage exceeds the cache budget, the VM continues without
caching. Searches can make multiple match attempts, each with a fresh cache
state. The query gives no linear-time guarantee. Configured timeouts still apply.

### Match timeouts

Pass a timeout in nanoseconds to `Regex.matcher(bytes, start, end, timeout)` or
`Regex.matcherNoRegion(bytes, start, end, timeout)`. You can also set it on a
matcher with `Matcher.setTimeout(timeout)`. Each match or search starts a fresh
time budget. Pass `-1` to disable the timeout.

The `matchInterruptible` and `searchInterruptible` methods throw
`org.joni.exception.TimeoutException`, a subclass of `InterruptedException`,
when a timeout is detected. `match` and `search` return `Matcher.INTERRUPTED` on
timeout or cancellation. The checks are cooperative and may overshoot the
budget, for example while a search prefilter scans the input. The timeout
applies to matching and searching only.

## License

Joni is released under the [MIT License](http://www.opensource.org/licenses/MIT).
