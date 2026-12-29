# jserv

A static file server in one Java file. No build step, no dependencies, no config.

```
java jserv.java                 # serve the current directory on :8080
java jserv.java 3000            # a different port
java jserv.java 3000 ~/public   # a different root
```

Open http://localhost:8080 and you get the index — `index.html` if there is one, otherwise a
directory listing.

## What it does

- serves files with the right `Content-Type` (html, css, js, json, svg, png, jpg, gif, woff2, …)
- directory listing when there is no `index.html`
- `HEAD` works, and it answers `405` to anything that is not GET/HEAD
- refuses paths that try to climb out of the root (`400`)
- one line per request in the terminal: time, method, path, status, bytes, ms

## Run it

Needs JDK 11 or newer — `java jserv.java` compiles and runs the single file in one go.
Nothing else: it uses `com.sun.net.httpserver`, which ships with the JDK.

```
$ java jserv.java 3000
jserv: http://localhost:3000/  ->  /home/you/site
jserv: ctrl-c to stop
```

## License

MIT
