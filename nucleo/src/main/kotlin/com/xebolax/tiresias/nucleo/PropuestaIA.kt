package com.xebolax.tiresias.nucleo

/**
 * Lo que propone la IA cuando se le pide hacer algo en la pantalla: la acción
 * siguiente, que Tiresias explica y hace si el usuario la confirma (o si ya ha
 * dicho que siga sin preguntar). Si [quedan] más para acabar lo pedido, se hace
 * esta y se le vuelve a preguntar con la pantalla nueva.
 *
 * La IA responde con un objeto JSON (a veces rodeado de texto o de ```):
 * `{"accion":"tocar","elemento":3,"explicacion":"Pulsar Enviar"}`. Las
 * coordenadas `x` e `y` van de 0 a 1000 sobre la captura, para los controles
 * que no están en la lista de elementos (juegos, apps sin accesibilidad).
 */
data class PropuestaIA(
	val accion: Tipo,
	val elemento: Int? = null,
	val x: Int? = null,
	val y: Int? = null,
	val texto: String? = null,
	val direccion: Direccion? = null,
	val explicacion: String = "",
	/** Si después de esta acción hacen falta más. */
	val quedan: Boolean = false,
	/** La IA avisa de que la acción no tiene vuelta atrás o afecta a otros (enviar, pagar, borrar). */
	val delicada: Boolean = false,
) {
	enum class Tipo { TOCAR, MANTENER, ESCRIBIR, DESPLAZAR, ATRAS, TERMINADO, NINGUNA }
	enum class Direccion { ARRIBA, ABAJO, IZQUIERDA, DERECHA }

	/** Si se puede hacer: cada acción necesita su dato (el elemento o el punto, el texto, la dirección). */
	val valida: Boolean
		get() = when (accion) {
			Tipo.TOCAR, Tipo.MANTENER -> elemento != null || (x in 0..1000 && y in 0..1000)
			Tipo.ESCRIBIR -> elemento != null && !texto.isNullOrEmpty()
			Tipo.DESPLAZAR -> direccion != null
			Tipo.ATRAS, Tipo.TERMINADO, Tipo.NINGUNA -> true
		}

	companion object {
		/** Comienzos de palabra de lo que no se hace nunca sin preguntar, aunque la IA no avise (español e inglés, sin tildes). */
		private val DELICADAS = listOf(
			"envi", "mandar", "publicar", "compartir", "pagar", "pago", "compra", "pedido", "suscri", "transfer", "bizum", "borrar", "elimin",
			"vaciar", "desinstalar", "restablecer", "formatear", "acept", "confirm", "autoriz", "permitir", "llamar", "videollamada", "bloquear",
			"send", "post", "publish", "share", "pay", "buy", "purchase", "order", "checkout", "subscri", "delete", "remove", "erase", "clear",
			"uninstall", "reset", "accept", "agree", "allow", "authori", "call", "block",
		)

		/** Si el nombre de un control o lo que explica la IA suena a algo que no tiene vuelta atrás. */
		fun pareceDelicada(texto: String): Boolean {
			val limpio = java.text.Normalizer.normalize(texto.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
			return limpio.split(Regex("[^\\p{L}]+")).any { palabra -> DELICADAS.any { palabra.startsWith(it) } }
		}

		private val CAMPO = Regex("\"([a-zA-Z_]+)\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|-?\\d+(?:\\.\\d+)?|null|true|false)")

		/** La propuesta de la respuesta de la IA, o null si no trae un JSON que sirva. */
		fun leer(respuesta: String): PropuestaIA? {
			val json = objeto(respuesta) ?: return null
			val campos = HashMap<String, String?>()
			for (m in CAMPO.findAll(json)) {
				val v = m.groupValues[2]
				campos[m.groupValues[1].lowercase()] = when {
					v == "null" -> null
					v.startsWith("\"") -> cadena(v.substring(1, v.length - 1))
					else -> v
				}
			}
			val accion = when (campos["accion"]?.lowercase()?.trim()) {
				"tocar", "pulsar", "tap", "click" -> Tipo.TOCAR
				"mantener", "long_press", "pulsacion_larga" -> Tipo.MANTENER
				"escribir", "type", "write" -> Tipo.ESCRIBIR
				"desplazar", "scroll" -> Tipo.DESPLAZAR
				"atras", "atrás", "volver", "back" -> Tipo.ATRAS
				"terminado", "hecho", "fin", "done" -> Tipo.TERMINADO
				"ninguna", "nada", "none", "responder" -> Tipo.NINGUNA
				else -> return null
			}
			val direccion = when (campos["direccion"]?.lowercase()?.trim()) {
				"arriba", "up" -> Direccion.ARRIBA
				"abajo", "down" -> Direccion.ABAJO
				"izquierda", "left" -> Direccion.IZQUIERDA
				"derecha", "right" -> Direccion.DERECHA
				else -> null
			}
			fun si(k: String) = campos[k]?.lowercase()?.trim() in setOf("true", "si", "sí", "yes", "1")
			fun numero(k: String) = campos[k]?.toDoubleOrNull()?.toInt()
			val explicacion = (campos["explicacion"] ?: campos["respuesta"] ?: campos["explanation"]).orEmpty().trim()
			return PropuestaIA(accion, numero("elemento"), numero("x"), numero("y"), campos["texto"], direccion, explicacion.take(400),
				quedan = si("quedan"), delicada = si("delicada"))
		}

		/** El primer objeto `{...}` completo de [s] (respetando las cadenas). */
		private fun objeto(s: String): String? {
			val inicio = s.indexOf('{').takeIf { it >= 0 } ?: return null
			var nivel = 0
			var enCadena = false
			var i = inicio
			while (i < s.length) {
				val c = s[i]
				when {
					enCadena && c == '\\' -> i++
					c == '"' -> enCadena = !enCadena
					!enCadena && c == '{' -> nivel++
					!enCadena && c == '}' -> if (--nivel == 0) return s.substring(inicio, i + 1)
				}
				i++
			}
			return null
		}

		private fun cadena(s: String): String {
			val r = StringBuilder()
			var i = 0
			while (i < s.length) {
				val c = s[i]
				if (c == '\\' && i + 1 < s.length) {
					when (val e = s[i + 1]) {
						'n' -> r.append('\n')
						't' -> r.append('\t')
						'u' -> if (i + 5 < s.length) {
							s.substring(i + 2, i + 6).toIntOrNull(16)?.let { r.append(it.toChar()) }
							i += 4
						}
						else -> r.append(e)
					}
					i += 2
					continue
				}
				r.append(c)
				i++
			}
			return r.toString()
		}
	}
}
