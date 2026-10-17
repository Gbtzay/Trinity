package org.trinityloader.core;

import java.net.URL;
import java.net.URLClassLoader;

public class TrinityClassLoader extends URLClassLoader {
    public TrinityClassLoader(URL[] urls, ClassLoader parent) {
        super("TrinityGameClassLoader", urls, parent);
    }

    public void addJarUrl(URL url) {
        super.addURL(url);
    }
}
