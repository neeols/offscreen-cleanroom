/**
 * Optional-mod discovery and narrow entry points into integration implementations.
 *
 * <p>
 * Check presence before loading helpers whose signatures reference optional classes. Legacy names such as NEI and MUI2
 * remain for compatibility, while the actual runtime integrations target HEI and ModularUI 3. Shader-context tagging
 * checks a class resource and does not require the shader mod to be installed.
 */
@javax.annotation.ParametersAreNonnullByDefault
package com.sbancuz.offscreen.compat;
