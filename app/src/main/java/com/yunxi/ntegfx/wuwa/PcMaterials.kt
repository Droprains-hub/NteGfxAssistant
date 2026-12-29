package com.yunxi.ntegfx.wuwa

/** One diffuse atlas per mobile mesh. Each material owns its UV seam vertices. */
internal class PcMaterials @JvmOverloads constructor(draws: Set<Int>, selection: Map<Int,String?>,
    body: Boolean, val effect: PcFx? = null, val gameSlots: IntArray? = null,
    val wingDraws: Set<Int> = emptySet()) {
    init { require(wingDraws.isEmpty() || gameSlots!=null && draws.containsAll(wingDraws)) }
    init {
        if (gameSlots!=null) require(body && gameSlots.size==draws.size &&
            gameSlots.toList()==gameSlots.sorted() && gameSlots.distinct()==listOf(3,4,5,7))
    }
    init { require(!body || effect==null) }
    init { require(draws.isNotEmpty() && selection.keys.containsAll(draws)) }
    val paths = draws.sorted().map { selection.getValue(it) }.distinct()
    private val tiles = draws.associateWith { paths.indexOf(selection.getValue(it)) }
    val size = if (body) 2048 else 1024
    private val grid = when (paths.size) {
        1 -> 1
        in 2..4 -> 2
        in 5..16 -> 4
        else -> throw IllegalArgumentException("最多支持 16 种颜色材质")
    }
    val edge = (if (effect==null) size else size/2)/grid
    fun tile(draw: Int) = tiles.getValue(draw)
    fun left(tile: Int) = 2048-size + tile%grid*edge
    fun top(tile: Int) = tile/grid*edge
    private val origins=IntArray(2*paths.size)
    private val repeats=IntArray(2*paths.size) { 1 }
    fun copies(tile:Int,axis:Int)=repeats[tile*2+axis]

    // Bake a finite repeat area instead of taking fract() at vertices, which
    // flips interpolation on triangles crossing a texture seam.
    fun fitUv(tile:Int,axis:Int,min:Float,max:Float) {
        require(min.isFinite() && max.isFinite() && min<=max)
        val start=kotlin.math.floor(min+.001f).toInt()
        val end=kotlin.math.ceil(max-.001f).toInt()
        val n=(end-start).coerceAtLeast(1)
        require(n<=4 && min>=-64f && max<=64f) { "uv-tiling-unsupported" }
        origins[tile*2+axis]=if (min>=-.001f && max<=1.001f) 0 else start
        repeats[tile*2+axis]=n
    }
    fun uv(tile: Int, axis: Int, coord: Float): Float {
        val c=(coord-origins[tile*2+axis])/copies(tile,axis)
        require(c in -.001f..1.001f) { "uv-tiling-unsupported" }
        val pixel = 1f + c.coerceIn(0f,1f)*(edge-2f)
        return if (axis==0) (left(tile)+pixel)/2048f else (top(tile)+pixel)/size
    }
}
