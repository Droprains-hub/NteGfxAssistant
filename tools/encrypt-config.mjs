/**
 * 把 config-src/*.ini 加密为 app/src/main/assets/config/*.bin
 *
 * 模板密钥从本地环境变量读取。
 *
 * 产物格式：magic(4) + iv(12) + ciphertext + tag(16)
 * tag 放末尾是为了对齐 Java/Kotlin 的 AES-GCM 约定（密文||tag）。
 *
 * 用法：node tools/encrypt-config.mjs
 */
import { createCipheriv, randomBytes } from 'node:crypto'
import { readFileSync, writeFileSync, readdirSync, mkdirSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SRC = join(ROOT, 'config-src')
const OUT = join(ROOT, 'app', 'src', 'main', 'assets', 'config')

const keyHex = process.env.NTEGFX_TEMPLATE_KEY_HEX ?? ''
  if (!/^[0-9a-fA-F]{64}$/.test(keyHex)) {
    throw new Error('Set NTEGFX_TEMPLATE_KEY_HEX to a locally supplied 256-bit key.')
  }
  const KEY = Buffer.from(keyHex, 'hex')
const MAGIC = Buffer.from('NGF1', 'ascii')

mkdirSync(OUT, { recursive: true })

const files = readdirSync(SRC).filter((f) => f.endsWith('.ini'))
for (const name of files) {
  const plain = readFileSync(join(SRC, name))
  const iv = randomBytes(12)
  const cipher = createCipheriv('aes-256-gcm', KEY, iv)
  const body = Buffer.concat([cipher.update(plain), cipher.final()])
  const tag = cipher.getAuthTag()
  const packed = Buffer.concat([MAGIC, iv, body, tag])
  const target = join(OUT, name.replace(/\.ini$/, '.bin'))
  writeFileSync(target, packed)
  console.log(`${name}  ${plain.length} B  ->  ${target.split(/[\\/]/).pop()}  ${packed.length} B`)
}
