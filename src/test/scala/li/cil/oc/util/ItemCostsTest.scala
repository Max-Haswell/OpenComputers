package li.cil.oc.util

import java.util
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, Executors, TimeUnit}

import li.cil.oc.api
import li.cil.oc.api.detail.{ItemAPI, ItemInfo}
import net.minecraft.init.{Blocks, Bootstrap, Items}
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.{CraftingManager, ShapelessRecipes}
import org.junit.runner.RunWith
import org.mockito.Mockito._
import org.scalatest.FlatSpec
import org.scalatest.Matchers._
import org.scalatest.junit.JUnitRunner
import org.scalatest.mock.MockitoSugar

// Vanilla registries (blocks, items, recipes) must be populated exactly once
// per JVM before tests use Items/Blocks fields or the crafting recipe list.
private object MinecraftBootstrap {
  Bootstrap.register()
}

/**
 * Regression test for the ConcurrentModificationException that NEI triggered
 * when computing material-cost tooltips from multiple worker threads while
 * the (live) crafting recipe list was being modified concurrently.
 */
@RunWith(classOf[JUnitRunner])
class ItemCostsTest extends FlatSpec with MockitoSugar {
  private val bootstrap = MinecraftBootstrap

  // ItemCosts object initialization requires api.Items to be set up.
  private val itemInfo = mock[ItemInfo]
  when(itemInfo.createItemStack(anyInt())).thenReturn(new ItemStack(Items.iron_ingot))
  private val itemAPI = mock[ItemAPI]
  when(itemAPI.get(anyString())).thenReturn(itemInfo)
  api.API.items = itemAPI

  // Vanilla crafted items that are not in ItemCosts' terminate cache, so
  // computing their ingredients exercises the recipe-list lookup path.
  private val craftedStacks = Seq(
    new ItemStack(Blocks.torch),
    new ItemStack(Blocks.furnace),
    new ItemStack(Items.diamond_sword),
    new ItemStack(Items.iron_sword),
    new ItemStack(Items.golden_sword),
    new ItemStack(Items.bow),
    new ItemStack(Items.arrow),
    new ItemStack(Blocks.chest),
    new ItemStack(Blocks.rail),
    new ItemStack(Items.flint_and_steel)
  )

  "ItemCosts" should "compute ingredients for a crafted item" in {
    // Torch = coal + stick (both terminated base materials).
    val result = ItemCosts.computeIngredients(new ItemStack(Blocks.torch))
    result.nonEmpty should be(true)
    result.exists(_._1.isItemEqual(new ItemStack(Items.coal))) should be(true)
    result.exists(_._1.isItemEqual(new ItemStack(Items.stick))) should be(true)
  }

  it should "return terminated base materials directly" in {
    val result = ItemCosts.computeIngredients(new ItemStack(Items.iron_ingot))
    result.nonEmpty should be(true)
    result.head._1.isItemEqual(new ItemStack(Items.iron_ingot)) should be(true)
  }

  it should "not throw ConcurrentModificationException under concurrent access" in {
    val recipes = CraftingManager.getInstance.getRecipeList
    val ingredients = new util.ArrayList[ItemStack]()
    ingredients.add(new ItemStack(Items.iron_ingot))
    val dummy = new ShapelessRecipes(new ItemStack(Items.iron_ingot), ingredients)

    val errors = new ConcurrentLinkedQueue[Throwable]()
    val start = new CountDownLatch(1)
    val done = new CountDownLatch(5)
    val pool = Executors.newFixedThreadPool(5)
    try {
      // Readers: simulate NEI worker threads computing tooltips in parallel.
      for (_ <- 1 to 4) {
        pool.execute(new Runnable {
          def run() {
            try {
              start.await()
              for (i <- 1 to 200) {
                val stack = craftedStacks(i % craftedStacks.size)
                // computeIngredients is the method that crashed inside NEI's
                // hasCosts tooltip calls; exercise it directly (hasCosts also
                // depends on FML mod loading via Mods, unavailable in tests).
                ItemCosts.computeIngredients(stack.copy())
              }
            } catch {
              case t: Throwable => errors.add(t)
            } finally {
              done.countDown()
            }
          }
        })
      }
      // Writer: simulate another thread modifying the recipe list concurrently.
      pool.execute(new Runnable {
        def run() {
          try {
            start.await()
            for (_ <- 1 to 200) {
              recipes.add(dummy)
              recipes.remove(dummy)
            }
          } catch {
            case t: Throwable => errors.add(t)
          } finally {
            done.countDown()
          }
        }
      })
      start.countDown()
      done.await(60, TimeUnit.SECONDS) should be(true)
    } finally {
      pool.shutdownNow()
      recipes.remove(dummy)
    }
    errors.isEmpty should be(true)
  }
}
