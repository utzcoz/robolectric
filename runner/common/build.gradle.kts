import org.robolectric.gradle.AndroidSdk

plugins {
  alias(libs.plugins.robolectric.deployed.java.module)
  alias(libs.plugins.robolectric.java.module)
}

dependencies {
  // The public API exposes Robolectric's Config, mode enums, and Configuration.
  api(project(":annotations"))
  api(project(":pluginapi"))
  implementation(project(":robolectric"))
  compileOnly(AndroidSdk.MAX_SDK.coordinates)
  compileOnly(libs.findbugs.jsr305)

  testImplementation(libs.junit4)
  testImplementation(libs.truth)
  testCompileOnly(AndroidSdk.MAX_SDK.coordinates)
  testRuntimeOnly(AndroidSdk.MAX_SDK.coordinates)
}
