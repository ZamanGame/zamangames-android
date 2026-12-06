package com.sanasoftware.zamangames;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real device profiles, so the default level is decided by a test and not by whoever owns the phone. */
public class DeviceTierTest {

  @Test public void thePhoneThatStruggledIsNotHigh() {
    // Samsung SM-A155F: 7.7 GB, 8 cores, Mali-G57 MC2. The old RAM+cores rule called it "high".
    DeviceTier.Tier t = DeviceTier.pick("MT6789", "mt6789", "Mali-G57 MC2", 7.7, 8, false);
    assertEquals(DeviceTier.BALANCED, t.level);
  }

  @Test public void flagshipsGetHigh() {
    assertEquals(DeviceTier.HIGH, DeviceTier.pick("SM8650", "qcom", "Adreno (TM) 750", 12.0, 8, false).level);
    assertEquals(DeviceTier.HIGH, DeviceTier.pick("SM8550", "qcom", "Adreno (TM) 740", 8.0, 8, false).level);
    assertEquals(DeviceTier.HIGH, DeviceTier.pick("Tensor G3", "google", "Mali-G715 MC10", 12.0, 9, false).level);
    assertEquals(DeviceTier.HIGH, DeviceTier.pick("Exynos 2400", "samsung", "Xclipse 940", 8.0, 10, false).level);
  }

  @Test public void weakGpuNeverGetsHigh() {
    assertEquals(DeviceTier.LOW, DeviceTier.pick("", "", "Mali-G52 MC1", 4.0, 8, false).level);
    assertEquals(DeviceTier.LOW, DeviceTier.pick("", "", "Adreno (TM) 610", 4.0, 8, false).level);
    assertEquals(DeviceTier.LOW, DeviceTier.pick("", "", "PowerVR Rogue GE8320", 3.5, 8, false).level);
  }

  @Test public void smallRamIsLowWhateverTheGpu() {
    assertEquals(DeviceTier.LOW, DeviceTier.pick("SM8550", "qcom", "Adreno (TM) 740", 2.9, 8, false).level);
    assertEquals(DeviceTier.LOW, DeviceTier.pick("SM8550", "qcom", "Adreno (TM) 740", 12.0, 8, true).level);
  }

  @Test public void unknownGpuStaysBalanced() {
    assertEquals(DeviceTier.BALANCED, DeviceTier.pick("", "", "", 6.0, 8, false).level);
    assertEquals(DeviceTier.BALANCED, DeviceTier.pick("SM1234", "qcom", "Some New Gpu 9000", 8.0, 8, false).level);
    assertEquals(DeviceTier.BALANCED, DeviceTier.pick("", "", null, 8.0, 8, false).level);
  }

  @Test public void gpuNamesAreClassified() {
    assertEquals(DeviceTier.GPU_WEAK, DeviceTier.gpuClass("Mali-G57 MC2"));
    assertEquals(DeviceTier.GPU_WEAK, DeviceTier.gpuClass("Mali-G31"));
    assertEquals(DeviceTier.GPU_MID, DeviceTier.gpuClass("Mali-G78 MP14"));
    assertEquals(DeviceTier.GPU_STRONG, DeviceTier.gpuClass("Mali-G78 MC14"));
    assertEquals(DeviceTier.GPU_STRONG, DeviceTier.gpuClass("Mali-G710 MC10"));
    assertEquals(DeviceTier.GPU_MID, DeviceTier.gpuClass("Adreno (TM) 660"));
    assertEquals(DeviceTier.GPU_WEAK, DeviceTier.gpuClass("Adreno (TM) 530"));
    assertEquals(DeviceTier.GPU_UNKNOWN, DeviceTier.gpuClass(""));
    assertEquals(DeviceTier.GPU_UNKNOWN, DeviceTier.gpuClass(null));
  }

  @Test public void reasonNamesWhatDecidedIt() {
    assertTrue(DeviceTier.pick("MT6789", "mt6789", "Mali-G57 MC2", 7.7, 8, false).reason.contains("Mali-G57 MC2"));
    assertEquals("low-ram-device", DeviceTier.pick("", "", "Mali-G57 MC2", 12.0, 8, true).reason);
    assertEquals("ram<3", DeviceTier.pick("", "", "Adreno (TM) 750", 2.5, 8, false).reason);
  }
}
