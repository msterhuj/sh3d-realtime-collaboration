package sh3drealtime.session;

/** What two participants must share exactly: the plug-in version and Sweet Home 3D's file format. */
public final class Version {
  public final String plugin;
  /** {@code Home.CURRENT_VERSION}. */
  public final long fileFormat;

  public Version(String plugin, long fileFormat) {
    this.plugin = plugin;
    this.fileFormat = fileFormat;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Version && plugin.equals(((Version) other).plugin)
        && fileFormat == ((Version) other).fileFormat;
  }

  @Override
  public int hashCode() {
    return plugin.hashCode() * 31 + Long.hashCode(fileFormat);
  }

  @Override
  public String toString() {
    return plugin + "/" + fileFormat;
  }
}
